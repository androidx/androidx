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

package androidx.appstate.dataflow.dsl

import androidx.appstate.dataflow.DataKey
import androidx.appstate.dataflow.DataflowRegistry
import androidx.appstate.dataflow.Reducer
import androidx.appstate.transform.testing.transformTest
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.kruth.assertThat
import kotlin.test.Test

class ReducerFactoryTest {

    @Test
    fun singletonReducerFactory_noDependencies_reducesAndUpdates() = transformTest {
        var name by mutableStateOf("Alice")
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories = mapOf(UsernameKey::class to reducerFactory("") { name }),
            )

        val state = registry.getState(UsernameKey)
        assertThat(state.value).isEqualTo("")

        advance()
        assertThat(state.value).isEqualTo("Alice")

        name = "Bob"
        advance()
        assertThat(state.value).isEqualTo("Bob")

        registry.dispose()
    }

    @Test
    fun singletonReducerFactory_upToFiveDependencies_pipesDataThroughGraph() = transformTest {
        var base by mutableIntStateOf(1)
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to reducerFactory(0) { base },
                        Key2::class to reducerFactory(0, dataOf(Key1)) { _, a -> a * 2 },
                        Key3::class to
                            reducerFactory(0, dataOf(Key1), dataOf(Key2)) { _, a, b -> a + b },
                        Key4::class to
                            reducerFactory(0, dataOf(Key1), dataOf(Key2), dataOf(Key3)) { _, a, b, c
                                ->
                                a + b + c
                            },
                        Key5::class to
                            reducerFactory(
                                0,
                                dataOf(Key1),
                                dataOf(Key2),
                                dataOf(Key3),
                                dataOf(Key4),
                            ) { _, a, b, c, d ->
                                a + b + c + d
                            },
                        SummaryData.Companion::class to
                            reducerFactory(
                                SummaryData(0),
                                dataOf(Key1),
                                dataOf(Key2),
                                dataOf(Key3),
                                dataOf(Key4),
                                dataOf(Key5),
                            ) { _, a, b, c, d, e ->
                                SummaryData(a + b + c + d + e)
                            },
                    ),
            )

        val summary = registry.getState(SummaryData)
        advance()
        // Key1=1, Key2=2, Key3=3, Key4=6, Key5=12 -> total = 24
        assertThat(summary.value).isEqualTo(SummaryData(24))

        base = 2
        advance()
        // Key1=2, Key2=4, Key3=6, Key4=12, Key5=24 -> total = 48
        assertThat(summary.value).isEqualTo(SummaryData(48))

        registry.dispose()
    }

    @Test
    fun parameterizedReducerFactory_isolatesStateAndCombinesDependencies() = transformTest {
        var isPlaying by mutableStateOf(false)
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        PlayerData.Companion::class to
                            reducerFactory(PlayerData(isPlaying = false)) {
                                PlayerData(isPlaying = isPlaying)
                            },
                        AlbumKey::class to
                            reducerFactory(
                                initialValue =
                                    AlbumData(albumId = -1, isPlaying = false, visits = 0),
                                dep1 = dataOf(PlayerData),
                            ) { key: AlbumKey, player ->
                                var visits by remember { mutableIntStateOf(1) }
                                AlbumData(
                                    albumId = key.albumId,
                                    isPlaying = player.isPlaying,
                                    visits = visits,
                                )
                            },
                    ),
            )

        val album1 = registry.getState(AlbumKey(albumId = 10))
        val album2 = registry.getState(AlbumKey(albumId = 20))
        advance()

        assertThat(album1.value).isEqualTo(AlbumData(albumId = 10, isPlaying = false, visits = 1))
        assertThat(album2.value).isEqualTo(AlbumData(albumId = 20, isPlaying = false, visits = 1))

        isPlaying = true
        advance()
        assertThat(album1.value).isEqualTo(AlbumData(albumId = 10, isPlaying = true, visits = 1))
        assertThat(album2.value).isEqualTo(AlbumData(albumId = 20, isPlaying = true, visits = 1))

        registry.dispose()
    }

    @Test
    fun lookupOf_dynamicallySwitchesAndDisposesParameterizedDependencies() = transformTest {
        val activeArtistIds = mutableSetOf<Int>()
        var selectedArtistId by mutableStateOf<Int?>(100)

        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        ArtistKey::class to
                            reducerFactory(initialValue = ArtistData(id = -1, name = "")) {
                                key: ArtistKey ->
                                DisposableEffect(key.artistId) {
                                    activeArtistIds.add(key.artistId)
                                    onDispose { activeArtistIds.remove(key.artistId) }
                                }
                                ArtistData(id = key.artistId, name = "Artist-${key.artistId}")
                            },
                        AlbumKey::class to
                            reducerFactory(
                                initialValue =
                                    AlbumData(albumId = -1, isPlaying = false, visits = 0),
                                dep1 = lookupOf(ArtistKey::class),
                            ) { key: AlbumKey, getArtist ->
                                val artistId = selectedArtistId
                                val artist =
                                    if (artistId != null) {
                                        getArtist(ArtistKey(artistId))
                                    } else {
                                        null
                                    }
                                AlbumData(
                                    albumId = key.albumId,
                                    isPlaying = false,
                                    visits = artist?.id ?: 0,
                                )
                            },
                    ),
            )

        val album = registry.getState(AlbumKey(albumId = 1))
        advance()
        assertThat(album.value.visits).isEqualTo(100)
        assertThat(activeArtistIds).containsExactly(100)

        // Switching to a different artist activates the new key and disposes the previous one
        selectedArtistId = 200
        advance()
        assertThat(album.value.visits).isEqualTo(200)
        assertThat(activeArtistIds).containsExactly(200)

        // Leaving the conditional branch disposes the upstream parameterized reducer completely
        selectedArtistId = null
        advance()
        assertThat(album.value.visits).isEqualTo(0)
        assertThat(activeArtistIds).isEmpty()

        registry.dispose()
    }

    @Test
    fun cascadingDisposal_disposesUpstreamReducersAndSupportsParentRegistry() = transformTest {
        var parentDisposed = 0
        var childMiddleDisposed = 0

        val parentRegistry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        UsernameKey::class to
                            reducerFactory("") {
                                DisposableEffect(Unit) { onDispose { parentDisposed++ } }
                                "Alice"
                            }
                    ),
            )

        val childRegistry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = parentRegistry,
                reducerFactories =
                    mapOf(
                        GreetingKey::class to
                            reducerFactory("", dataOf(UsernameKey)) { _, username ->
                                DisposableEffect(Unit) { onDispose { childMiddleDisposed++ } }
                                "Hello, $username!"
                            },
                        BannerKey::class to DelegatedBannerReducerFactory(prefix = "[Banner]"),
                    ),
            )

        val bannerState = childRegistry.getState(BannerKey)
        advance()
        assertThat(bannerState.value).isEqualTo("[Banner] Hello, Alice!")
        assertThat(parentDisposed).isEqualTo(0)
        assertThat(childMiddleDisposed).isEqualTo(0)

        // Disposing downstream state cascades disposal through GreetingKey up to parent's
        // UsernameKey
        bannerState.dispose()
        advance()
        assertThat(childMiddleDisposed).isEqualTo(1)
        assertThat(parentDisposed).isEqualTo(1)

        childRegistry.dispose()
        parentRegistry.dispose()
    }

    // Demonstrates @Inject-style class delegation via `by reducerFactory(...)`
    private class DelegatedBannerReducerFactory(prefix: String) :
        Reducer.Factory<BannerKey, String> by reducerFactory(
            initialValue = "",
            dep1 = dataOf(GreetingKey),
            reduce = { _, greeting -> "$prefix $greeting" },
        )

    private data object UsernameKey : DataKey<String>

    private data object GreetingKey : DataKey<String>

    private data object BannerKey : DataKey<String>

    private data object Key1 : DataKey<Int>

    private data object Key2 : DataKey<Int>

    private data object Key3 : DataKey<Int>

    private data object Key4 : DataKey<Int>

    private data object Key5 : DataKey<Int>

    private data class SummaryData(val total: Int) {
        companion object : DataKey<SummaryData>
    }

    private data class PlayerData(val isPlaying: Boolean) {
        companion object : DataKey<PlayerData>
    }

    private data class AlbumKey(val albumId: Int) : DataKey<AlbumData>

    private data class AlbumData(val albumId: Int, val isPlaying: Boolean, val visits: Int)

    private data class ArtistKey(val artistId: Int) : DataKey<ArtistData>

    private data class ArtistData(val id: Int, val name: String)
}
