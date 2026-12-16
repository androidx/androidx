/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.people.internal

import android.content.Context
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class PeopleBackendResolverTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun resolve_whenGooglePlayServicesSelectsItself_usesItWithoutProbingThePlatform() = runTest {
        val playServices = AvailableBackend()
        var platformProbes = 0
        val resolver =
            BackendResolver(
                platform = {
                    platformProbes++
                    AvailableBackend()
                },
                playServices = { playServices },
            )

        val result = resolver.resolve(context)

        assertThat(result).isSameInstanceAs(playServices)
        assertThat(platformProbes).isEqualTo(0)
    }

    @Test
    fun resolve_whenGooglePlayServicesDefersOrIsAbsent_usesThePlatform() = runTest {
        val platform = AvailableBackend()
        val resolver = BackendResolver(platform = { platform }, playServices = { null })

        val result = resolver.resolve(context)

        assertThat(result).isSameInstanceAs(platform)
    }

    @Test
    fun resolve_whenGooglePlayServicesDisablesPeopleProvider_isUnavailableWithoutProbingPlatform() =
        runTest {
            var platformProbes = 0
            val resolver =
                BackendResolver(
                    platform = {
                        platformProbes++
                        AvailableBackend()
                    },
                    playServices = { UnavailablePeopleBackend },
                )

            val result = resolver.resolve(context)

            assertThat(result).isSameInstanceAs(UnavailablePeopleBackend)
            assertThat(platformProbes).isEqualTo(0)
        }

    @Test
    fun resolve_withNeitherPeopleProvider_isUnavailable() = runTest {
        val resolver = BackendResolver(platform = { null }, playServices = { null })

        val result = resolver.resolve(context)

        assertThat(result).isSameInstanceAs(UnavailablePeopleBackend)
    }

    @Test
    fun resolve_whenCalledRepeatedly_probesOnce() = runTest {
        var probes = 0
        val resolver =
            BackendResolver(
                platform = { null },
                playServices = {
                    probes++
                    null
                },
            )

        val first = resolver.resolve(context)
        val second = resolver.resolve(context)

        assertThat(second).isSameInstanceAs(first)
        assertThat(probes).isEqualTo(1)
    }

    @Test
    fun resolve_afterATransientFailure_probesAgain() = runTest {
        val playServices = AvailableBackend()
        var platformProbes = 0
        var fail = true
        val resolver =
            BackendResolver(
                platform = {
                    platformProbes++
                    AvailableBackend()
                },
                playServices = {
                    if (fail) throw IllegalStateException("Binder died") else playServices
                },
            )

        val first = resolver.resolve(context)
        fail = false
        val second = resolver.resolve(context)

        assertThat(first).isSameInstanceAs(UnavailablePeopleBackend)
        assertThat(platformProbes).isEqualTo(0)
        assertThat(second).isSameInstanceAs(playServices)
    }

    @Test
    fun resolve_whenCancelled_cachesNothing() = runTest {
        val platform = AvailableBackend()
        var cancel = true
        val resolver =
            BackendResolver(
                platform = { if (cancel) throw CancellationException("Cancelled") else platform },
                playServices = { null },
            )

        val first = runCatching { resolver.resolve(context) }
        cancel = false
        val second = resolver.resolve(context)

        assertThat(first.exceptionOrNull()).isInstanceOf(CancellationException::class.java)
        assertThat(second).isSameInstanceAs(platform)
    }

    @Test
    fun peopleBackendResolver_withoutAnyPeopleProvider_isUnavailable() = runTest {
        // Robolectric runs below Android 37.2, and people-play-services is not on the classpath.
        val result = PeopleBackendResolver.resolve(context)

        assertThat(result).isSameInstanceAs(UnavailablePeopleBackend)
    }

    @Test
    fun setPlayServicesFactoryForTesting_replacesTheCachedBackendUntilCleared() = runTest {
        val playServices = AvailableBackend()
        // Caches the backend without the override first, so that the override must reset it.
        assertThat(PeopleBackendResolver.resolve(context))
            .isSameInstanceAs(UnavailablePeopleBackend)

        try {
            PeopleBackendResolver.setPlayServicesFactoryForTesting(
                object : PeopleBackendFactory {
                    override suspend fun create(context: Context): PeopleBackend = playServices
                }
            )

            assertThat(PeopleBackendResolver.resolve(context)).isSameInstanceAs(playServices)
        } finally {
            PeopleBackendResolver.setPlayServicesFactoryForTesting(null)
        }
        assertThat(PeopleBackendResolver.resolve(context))
            .isSameInstanceAs(UnavailablePeopleBackend)
    }

    @Test
    fun loadByName_withAFactory_returnsANewInstance() {
        val factory = loadByName(TestFactory::class.java.name, PeopleBackendFactory::class.java)

        assertThat(factory).isInstanceOf(TestFactory::class.java)
    }

    @Test
    fun loadByName_withoutTheClass_returnsNull() {
        val factory =
            loadByName(
                "androidx.people.playservices.DoesNotExist",
                PeopleBackendFactory::class.java,
            )

        assertThat(factory).isNull()
    }

    @Test
    fun loadByName_withoutANoArgumentConstructor_returnsNull() {
        val factory =
            loadByName(
                FactoryWithoutNoArgumentConstructor::class.java.name,
                PeopleBackendFactory::class.java,
            )

        assertThat(factory).isNull()
    }

    @Test
    fun loadByName_withAClassThatIsNotAFactory_returnsNull() {
        val factory = loadByName(NotAFactory::class.java.name, PeopleBackendFactory::class.java)

        assertThat(factory).isNull()
    }

    /** A backend distinct from [UnavailablePeopleBackend], for identity checks. */
    private class AvailableBackend : PeopleBackend by UnavailablePeopleBackend {
        override val isAvailable: Boolean = true
    }

    class TestFactory : PeopleBackendFactory {
        override suspend fun create(context: Context): PeopleBackend? = null
    }

    class FactoryWithoutNoArgumentConstructor(@Suppress("unused") private val name: String) :
        PeopleBackendFactory {
        override suspend fun create(context: Context): PeopleBackend? = null
    }

    class NotAFactory
}
