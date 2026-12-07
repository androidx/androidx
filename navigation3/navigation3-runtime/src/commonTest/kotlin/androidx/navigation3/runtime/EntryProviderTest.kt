/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.navigation3.runtime

import androidx.kruth.assertThat
import kotlin.test.Test
import kotlin.test.fail

class EntryProviderTest {

    @Test
    fun entryProvider_withUniqueInitializers_returnsEntries() {
        val provider = entryProvider {
            entry("first", "first") {}
            entry("second", "second") {}
        }

        val entry1 = provider.invoke("first")
        val entry2 = provider.invoke("second")

        assertThat(entry1.contentKey).isEqualTo("first")
        assertThat(entry2.contentKey).isEqualTo("second")
    }

    @Test
    fun entryProvider_properlyCreatesMetadata() {
        val provider = entryProvider {
            entry("first", "first", metadata = { mapOf("feature1" to 1) }) {}
        }

        val entry1 = provider.invoke("first")

        assertThat(entry1.metadata["feature1"]).isEqualTo(1)
    }

    @Test
    fun entryProvider_getKeyArgsFromMetadataWithObject() {
        val provider = entryProvider {
            entry(MyKey("testArg"), "first", metadata = { mapOf("arg1" to it.name) }) {}
        }

        val entry1 = provider.invoke(MyKey("testArg"))

        assertThat(entry1.metadata["arg1"]).isEqualTo("testArg")
    }

    @Test
    fun entryProvider_getKeyArgsFromMetadataWithClass() {
        val provider = entryProvider { entry<MyKey>(metadata = { mapOf("arg1" to it.name) }) {} }

        val entry1 = provider.invoke(MyKey("testArg"))

        assertThat(entry1.metadata["arg1"]).isEqualTo("testArg")
    }

    @Test
    fun entryProvider_withDuplicatedInitializers_throwsException() {
        try {
            entryProvider {
                entry("first") {}
                entry("first") {}
            }
            fail("Expected `IllegalArgumentException` but no exception has been throw.")
        } catch (e: IllegalArgumentException) {
            assertThat(e)
                .hasMessageThat()
                .isEqualTo("An `entry` with the key `key` has already been added: first.")
        }
    }

    @Test
    fun entryProvider_noInitializers_getsInvalidEntry() {
        val provider = entryProvider<Any> {}
        try {
            val _ = provider.invoke("something")
            fail("Expected `IllegalStateException` but no exception has been throw.")
        } catch (e: IllegalStateException) {
            assertThat(e).hasMessageThat().isEqualTo("Unknown screen something")
        }
    }

    @Test
    fun entryProvider_nestedMetadataWithLambda() {
        // makes the lambda value stateful so that it is re-evaluated like in Android
        val value = "First"
        val provider = entryProvider {
            entry<First>(metadata = { metadata { put(TestNavMetadataKey) { value } } }) {}
        }

        val entry1 = provider.invoke(First)
        val metadata1 = entry1.metadata

        val entry2 = provider.invoke(First)
        val metadata2 = entry2.metadata

        assertThat(entry1).isEqualTo(entry2)
        assertThat(metadata1).isEqualTo(metadata2)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun entryProvider_nestedMetadataWithLambda_dynamicLambdaReturnValue() {
        // makes the lambda value stateful so that it is re-evaluated like in Android
        var lambdaReturnValue = "start"
        val provider = entryProvider {
            entry<First>(
                metadata = { metadata { put(TestNavMetadataKey) { lambdaReturnValue } } }
            ) {}
        }

        val entry1 = provider.invoke(First)
        val metadata1 = entry1.metadata
        val value1 = (metadata1.entries.first().value as () -> String).invoke()

        lambdaReturnValue = "end"

        val entry2 = provider.invoke(First)
        val metadata2 = entry2.metadata
        val value2 = (metadata2.entries.first().value as () -> String).invoke()

        assertThat(value1).isEqualTo("start")
        assertThat(value2).isEqualTo("end")
        assertThat(entry1).isEqualTo(entry2)
        assertThat(metadata1).isEqualTo(metadata2)
    }

    @Test
    fun entryProvider_prioritizeKeyInstance() {
        val provider = entryProvider {
            entry(MyKey("testArg"), "first") {}
            entry<MyKey>(clazzContentKey = { "second" }) {}
        }

        val entry = provider.invoke(MyKey("testArg"))

        assertThat(entry.contentKey).isEqualTo("first")
    }

    @Test
    fun entryProviderScope_customSubclass_buildsEntries() {
        class CustomEntryProviderScope<T : Any>(fallback: (T) -> NavEntry<T>) :
            EntryProviderScope<T>(fallback) {
            fun customEntry(key: T, contentKey: String) {
                entry(key, contentKey = contentKey) {}
            }
        }

        val provider =
            CustomEntryProviderScope<String>(
                    fallback = { key -> NavEntry(key, contentKey = "fallback_$key") {} }
                )
                .apply {
                    entry("first", contentKey = "first_content") {}
                    customEntry("second", contentKey = "second_content")
                }
                .build()

        assertThat(provider.invoke("first").contentKey).isEqualTo("first_content")
        assertThat(provider.invoke("second").contentKey).isEqualTo("second_content")
        assertThat(provider.invoke("unknown").contentKey).isEqualTo("fallback_unknown")
    }
}

private object TestNavMetadataKey : NavMetadataKey<() -> String>

object First

object Second

data class MyKey(val name: String)
