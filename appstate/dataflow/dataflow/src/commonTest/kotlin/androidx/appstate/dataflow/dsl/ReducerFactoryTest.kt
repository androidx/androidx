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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.kruth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ReducerFactoryTest {

    @Test
    fun singletonReducerFactory_noDependencies_reducesAndUpdates() = transformTest {
        var name by mutableStateOf("Alice")
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(UsernameKey::class to reducerFactory { _: UsernameKey -> name }),
            )

        val state = registry.getState(UsernameKey)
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
                        Key1::class to reducerFactory { _: Key1 -> base },
                        Key2::class to reducerFactory(dataOf(Key1)) { _: Key2, a -> a * 2 },
                        Key3::class to
                            reducerFactory(dataOf(Key1), dataOf(Key2)) { _: Key3, a, b -> a + b },
                        Key4::class to
                            reducerFactory(dataOf(Key1), dataOf(Key2), dataOf(Key3)) {
                                _: Key4,
                                a,
                                b,
                                c ->
                                a + b + c
                            },
                        Key5::class to
                            reducerFactory(
                                dataOf(Key1),
                                dataOf(Key2),
                                dataOf(Key3),
                                dataOf(Key4),
                            ) { _: Key5, a, b, c, d ->
                                a + b + c + d
                            },
                        SummaryData.Companion::class to
                            reducerFactory(
                                dataOf(Key1),
                                dataOf(Key2),
                                dataOf(Key3),
                                dataOf(Key4),
                                dataOf(Key5),
                            ) { _: SummaryData.Companion, a, b, c, d, e ->
                                SummaryData(a + b + c + d + e)
                            },
                    ),
            )

        val summary = registry.getState(SummaryData)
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
                            reducerFactory { _: PlayerData.Companion ->
                                PlayerData(isPlaying = isPlaying)
                            },
                        AlbumKey::class to
                            reducerFactory(dep1 = dataOf(PlayerData)) { key: AlbumKey, player ->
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
                            reducerFactory { key: ArtistKey ->
                                DisposableEffect(key.artistId) {
                                    activeArtistIds.add(key.artistId)
                                    onDispose { activeArtistIds.remove(key.artistId) }
                                }
                                ArtistData(id = key.artistId, name = "Artist-${key.artistId}")
                            },
                        AlbumKey::class to
                            reducerFactory(dep1 = lookupOf(ArtistKey::class)) {
                                key: AlbumKey,
                                getArtist ->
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
                            reducerFactory { _: UsernameKey ->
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
                            reducerFactory(dataOf(UsernameKey)) { _: GreetingKey, username ->
                                DisposableEffect(Unit) { onDispose { childMiddleDisposed++ } }
                                "Hello, $username!"
                            },
                        BannerKey::class to DelegatedBannerReducerFactory(prefix = "[Banner]"),
                    ),
            )

        val bannerState = childRegistry.getState(BannerKey)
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

    @Test
    fun deferredBoundaryWithSynchronousUpstream_resolvesEntireChainInSinglePass() = transformTest {
        var base by mutableIntStateOf(1)
        var summaryInvocations = 0
        var leafInvocations = 0

        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                leafInvocations++
                                base
                            },
                        Key2::class to reducerFactory(dataOf(Key1)) { _: Key2, a -> a * 2 },
                        Key3::class to
                            reducerFactory(dataOf(Key1), dataOf(Key2)) { _: Key3, a, b -> a + b },
                        Key4::class to
                            reducerFactory(dataOf(Key1), dataOf(Key2), dataOf(Key3)) {
                                _: Key4,
                                a,
                                b,
                                c ->
                                a + b + c
                            },
                        Key5::class to
                            reducerFactory(
                                dataOf(Key1),
                                dataOf(Key2),
                                dataOf(Key3),
                                dataOf(Key4),
                            ) { _: Key5, a, b, c, d ->
                                a + b + c + d
                            },
                        SummaryData.Companion::class to
                            reducerFactory(
                                dataOf(Key1),
                                dataOf(Key2),
                                dataOf(Key3),
                                dataOf(Key4),
                                dataOf(Key5),
                            ) { _: SummaryData.Companion, a, b, c, d, e ->
                                summaryInvocations++
                                SummaryData(a + b + c + d + e)
                            },
                    ),
            )

        // Calling getState with initialValue does not execute any reducer synchronously
        val summary = registry.getState(SummaryData, initialValue = SummaryData(-1))
        assertThat(summary.value).isEqualTo(SummaryData(-1))
        assertThat(summaryInvocations).isEqualTo(0)
        assertThat(leafInvocations).isEqualTo(0)

        // A single advance resolves all 5 synchronous upstream hops in one pass
        advance()
        assertThat(summary.value).isEqualTo(SummaryData(24))
        assertThat(summaryInvocations).isEqualTo(1)
        assertThat(leafInvocations).isEqualTo(1)

        base = 2
        advance()
        assertThat(summary.value).isEqualTo(SummaryData(48))

        registry.dispose()
    }

    @Test
    fun deferredBoundaryOnBackgroundDispatcher_resolvesUpstreamChainAsynchronously() =
        transformTest {
            val computed = CompletableDeferred<SummaryData>()
            val registry =
                DataflowRegistry(
                    coroutineContext = Dispatchers.Default,
                    reducerFactories =
                        mapOf(
                            Key1::class to reducerFactory { _: Key1 -> 10 },
                            Key2::class to reducerFactory(dataOf(Key1)) { _: Key2, a -> a * 3 },
                            SummaryData.Companion::class to
                                reducerFactory(dataOf(Key2)) { _: SummaryData.Companion, b ->
                                    SummaryData(b + 5).also { computed.complete(it) }
                                },
                        ),
                )

            val summary = registry.getState(SummaryData, initialValue = SummaryData(-1))
            assertThat(summary.value).isEqualTo(SummaryData(-1))

            // Trigger snapshot notification in case an earlier test initialized
            // GlobalSnapshotManager
            // with a TestDispatcher.
            Snapshot.sendApplyNotifications()
            val result = withContext(Dispatchers.Default) { computed.await() }
            assertThat(result).isEqualTo(SummaryData(35))

            registry.dispose()
        }

    @Test
    fun sendEvent_handledByTargetOrSupertype() = transformTest {
        val handledBy = mutableListOf<String>()
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                EventEffect<SubFooEvent> { handledBy.add("dep") }
                                1
                            },
                        Key2::class to
                            reducerFactory(dataOf(Key1)) { _: Key2, dep ->
                                EventEffect<FooEvent> { handledBy.add("target") }
                                dep
                            },
                    ),
            )

        registry.getState(Key2)

        registry.sendEvent(Key2, SubFooEvent)
        assertThat(handledBy).containsExactly("target")
        registry.dispose()
    }

    @Test
    fun sendEvent_forwardsInDependencyDeclarationOrderAndStopsAtFirstMatch() = transformTest {
        val handledBy = mutableListOf<String>()
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                EventEffect<FooEvent> { handledBy.add("dep1") }
                                1
                            },
                        Key2::class to
                            reducerFactory { _: Key2 ->
                                EventEffect<BarEvent> { handledBy.add("dep2") }
                                2
                            },
                        Key3::class to
                            reducerFactory { _: Key3 ->
                                EventEffect<BarEvent> { handledBy.add("dep3") }
                                3
                            },
                        Key4::class to
                            reducerFactory(dataOf(Key1), dataOf(Key2), dataOf(Key3)) {
                                _: Key4,
                                _,
                                _,
                                _ ->
                                EventEffect<FooEvent> { handledBy.add("target") }
                                4
                            },
                    ),
            )

        registry.getState(Key4)

        registry.sendEvent(Key4, BarEvent)
        assertThat(handledBy).containsExactly("dep2")
        registry.dispose()
    }

    @Test
    fun sendEvent_searchesDependenciesBreadthFirst() = transformTest {
        val handledBy = mutableListOf<String>()
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        // Grandparent reachable via dep1 (depth 2)
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                EventEffect<BarEvent> { handledBy.add("grandparent-via-dep1") }
                                1
                            },
                        // Direct dep1 (depth 1), does not handle BarEvent
                        Key2::class to
                            reducerFactory(dataOf(Key1)) { _: Key2, dep ->
                                EventEffect<FooEvent> { handledBy.add("dep1") }
                                dep
                            },
                        // Direct dep2 (depth 1), handles BarEvent
                        Key3::class to
                            reducerFactory { _: Key3 ->
                                EventEffect<BarEvent> { handledBy.add("dep2") }
                                3
                            },
                        // Target (depth 0)
                        Key4::class to
                            reducerFactory(dataOf(Key2), dataOf(Key3)) { _: Key4, a, b -> a + b },
                    ),
            )

        registry.getState(Key4)

        registry.sendEvent(Key4, BarEvent)
        assertThat(handledBy).containsExactly("dep2")
        registry.dispose()
    }

    @Test
    fun sendEvent_lookupOfSlotOrderedBeforeLaterDependencyAndUpdatesDynamically() = transformTest {
        val handledBy = mutableListOf<String>()
        var selectedArtistId by mutableStateOf<Int?>(100)
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        ArtistKey::class to
                            reducerFactory { key: ArtistKey ->
                                EventEffect<BarEvent> { handledBy.add("artist-${key.artistId}") }
                                ArtistData(key.artistId, "Artist-${key.artistId}")
                            },
                        PlayerData.Companion::class to
                            reducerFactory { _: PlayerData.Companion ->
                                EventEffect<BarEvent> { handledBy.add("player") }
                                PlayerData(true)
                            },
                        AlbumKey::class to
                            reducerFactory(
                                dep1 = lookupOf(ArtistKey::class),
                                dep2 = dataOf(PlayerData),
                            ) { key: AlbumKey, getArtist, player ->
                                val artist = selectedArtistId?.let { getArtist(ArtistKey(it)) }
                                AlbumData(key.albumId, player.isPlaying, artist?.id ?: 0)
                            },
                    ),
            )

        registry.getState(AlbumKey(1))

        // Even though dataOf(PlayerData) resolves before getArtist(...) executes inside reduce,
        // dep1 (lookupOf) precedes dep2 (dataOf).
        registry.sendEvent(AlbumKey(1), BarEvent)

        selectedArtistId = 200
        advance()
        registry.sendEvent(AlbumKey(1), BarEvent)

        selectedArtistId = null
        advance()
        registry.sendEvent(AlbumKey(1), BarEvent)

        // dep1 event handler (lookupOf) precedes dep2 (dataOf)
        assertThat(handledBy).containsExactly("artist-100", "artist-200", "player").inOrder()
        registry.dispose()
    }

    @Test
    fun sendEvent_diamondDependencyGraph_terminatesAndForwardsToSharedAncestor() = transformTest {
        val handledBy = mutableListOf<String>()
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                EventEffect<BarEvent> { handledBy.add("shared") }
                                1
                            },
                        Key2::class to reducerFactory(dataOf(Key1)) { _: Key2, a -> a },
                        Key3::class to reducerFactory(dataOf(Key1)) { _: Key3, a -> a },
                        Key4::class to
                            reducerFactory(dataOf(Key2), dataOf(Key3)) { _: Key4, a, b -> a + b },
                    ),
            )

        registry.getState(Key4)

        registry.sendEvent(Key4, BarEvent)
        registry.sendEvent(Key4, FooEvent())
        assertThat(handledBy).containsExactly("shared")
        registry.dispose()
    }

    @Test
    fun sendEvent_forwardsAcrossParentRegistryBoundary() = transformTest {
        val handledBy = mutableListOf<String>()
        val parentRegistry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        UsernameKey::class to
                            reducerFactory { _: UsernameKey ->
                                EventEffect<BarEvent> { handledBy.add("parent-username") }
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
                            reducerFactory(dataOf(UsernameKey)) { _: GreetingKey, username ->
                                "Hello, $username!"
                            }
                    ),
            )

        childRegistry.getState(GreetingKey)

        childRegistry.sendEvent(GreetingKey, BarEvent)
        assertThat(handledBy).containsExactly("parent-username")

        childRegistry.dispose()
        parentRegistry.dispose()
    }

    @Test
    fun sendEvent_insideHandler_forwardsUnhandledEventToDependency() = transformTest {
        val log = mutableListOf<String>()
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                EventEffect<BarEvent> { log.add("dep-bar") }
                                1
                            },
                        Key2::class to
                            reducerFactory(dataOf(Key1)) { _: Key2, dep ->
                                EventEffect<FooEvent> {
                                    log.add("target-foo")
                                    sendEvent(BarEvent)
                                }
                                dep
                            },
                    ),
            )

        registry.getState(Key2)

        registry.sendEvent(Key2, FooEvent())
        assertThat(log).containsExactly("target-foo", "dep-bar").inOrder()
        registry.dispose()
    }

    @Test
    fun sendEvent_insideReducerScope_skipsSelfAndForwardsToDependencies() = transformTest {
        val log = mutableListOf<String>()
        var trigger by mutableIntStateOf(0)
        lateinit var dispatchFromScope: (Any) -> Unit
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                EventEffect<FooEvent> { log.add("upstream-foo") }
                                1
                            },
                        Key2::class to
                            reducerFactory(dataOf(Key1)) { _: Key2, dep ->
                                EventEffect<FooEvent> {
                                    log.add("target-foo")
                                    // Re-emitting the same event type must not recurse into Key2;
                                    // it propagates upstream to Key1.
                                    sendEvent(FooEvent())
                                }
                                val currentTrigger = trigger
                                LaunchedEffect(currentTrigger) {
                                    if (currentTrigger > 0) {
                                        sendEvent(FooEvent())
                                    }
                                }
                                dispatchFromScope = { event -> sendEvent(event) }
                                dep
                            },
                    ),
            )

        // Keep Key1 active independently so we can also verify disposal of Key2 stops dispatch.
        val upstreamState = registry.getState(Key1)
        val targetState = registry.getState(Key2)

        registry.sendEvent(Key2, FooEvent())
        assertThat(log).containsExactly("target-foo", "upstream-foo").inOrder()

        trigger = 1
        advance()
        assertThat(log).containsExactly("target-foo", "upstream-foo", "upstream-foo").inOrder()

        dispatchFromScope(FooEvent())
        assertThat(log)
            .containsExactly("target-foo", "upstream-foo", "upstream-foo", "upstream-foo")
            .inOrder()

        // Once Key2 is disposed, a retained callback must not dispatch to still-active Key1.
        targetState.dispose()
        dispatchFromScope(FooEvent())
        assertThat(log)
            .containsExactly("target-foo", "upstream-foo", "upstream-foo", "upstream-foo")
            .inOrder()

        upstreamState.dispose()
        registry.dispose()
    }

    @Test
    fun sendEvent_insideLaunchedEffect_forwardsToDependencyTree() = transformTest {
        var trigger by mutableIntStateOf(0)
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                var count by remember { mutableIntStateOf(0) }
                                EventEffect<BarEvent> { count++ }
                                count
                            },
                        Key2::class to reducerFactory(dataOf(Key1)) { _: Key2, dep -> dep },
                        Key3::class to
                            reducerFactory(dataOf(Key2)) { _: Key3, dep ->
                                LaunchedEffect(Unit) { sendEvent(BarEvent) }
                                LaunchedEffect(trigger) {
                                    if (trigger > 0) {
                                        sendEvent(BarEvent)
                                    }
                                }
                                dep
                            },
                    ),
            )

        val state = registry.getState(Key3)
        advance()
        assertThat(state.value).isEqualTo(1)

        trigger = 1
        advance()
        advance()
        assertThat(state.value).isEqualTo(2)
        registry.dispose()
    }

    @Test
    fun sendEvent_insideReducerScope_isolatedToOwnDependencyTree() = transformTest {
        val handledBy = mutableListOf<String>()
        var upstreamHandlesBar by mutableStateOf(true)
        var trigger by mutableIntStateOf(0)
        var eventEffectDispatchedCount = 0
        var launchedEffectDispatchedCount = 0

        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        // Upstream dependency of Key2
                        Key1::class to
                            reducerFactory { _: Key1 ->
                                if (upstreamHandlesBar) {
                                    EventEffect<BarEvent> { handledBy.add("upstream-key1") }
                                }
                                1
                            },
                        // Target reducer under test: only Key1 is in its dependency tree
                        Key2::class to
                            reducerFactory(dataOf(Key1)) { _: Key2, dep ->
                                EventEffect<FooEvent> {
                                    sendEvent(BarEvent)
                                    eventEffectDispatchedCount++
                                }
                                LaunchedEffect(trigger) {
                                    if (trigger > 0) {
                                        sendEvent(BarEvent)
                                        launchedEffectDispatchedCount++
                                    }
                                }
                                dep
                            },
                        // Downstream dependent of Key2 (outside Key2's dependency tree)
                        Key3::class to
                            reducerFactory(dataOf(Key2)) { _: Key3, dep ->
                                EventEffect<BarEvent> { handledBy.add("downstream-key3") }
                                dep
                            },
                        // Unconnected active reducer in the same registry
                        Key4::class to
                            reducerFactory { _: Key4 ->
                                EventEffect<BarEvent> { handledBy.add("unconnected-key4") }
                                4
                            },
                    ),
            )

        // Activate unconnected Key4 first, then downstream Key3 (which activates Key2 -> Key1)
        registry.getState(Key4)
        registry.getState(Key3)

        // All of Key1, Key3, and Key4 handle BarEvent, but Key2 only routes to its own upstream
        registry.sendEvent(Key2, FooEvent())
        assertThat(eventEffectDispatchedCount).isEqualTo(1)
        assertThat(handledBy).containsExactly("upstream-key1")

        // Once Key1 stops handling BarEvent, Key2's sendEvent must not fall through to downstream
        // Key3 or unconnected Key4 (from either EventEffect or LaunchedEffect)
        upstreamHandlesBar = false
        advance()

        registry.sendEvent(Key2, FooEvent())
        assertThat(eventEffectDispatchedCount).isEqualTo(2)
        assertThat(handledBy).containsExactly("upstream-key1")

        trigger = 1
        advance()
        assertThat(launchedEffectDispatchedCount).isEqualTo(1)
        assertThat(handledBy).containsExactly("upstream-key1")
        registry.dispose()
    }

    // Demonstrates @Inject-style class delegation via `by reducerFactory(...)`
    private class DelegatedBannerReducerFactory(prefix: String) :
        Reducer.Factory<BannerKey, String> by reducerFactory(
            dep1 = dataOf(GreetingKey),
            reduce = { _, greeting -> "$prefix $greeting" },
        )

    private open class FooEvent

    private data object SubFooEvent : FooEvent()

    private data object BarEvent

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
