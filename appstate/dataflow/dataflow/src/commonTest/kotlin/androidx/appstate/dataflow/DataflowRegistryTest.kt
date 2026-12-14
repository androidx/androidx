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

package androidx.appstate.dataflow

import androidx.appstate.transform.testing.transformTest
import androidx.collection.intListOf
import androidx.collection.mutableIntListOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlinx.coroutines.test.TestDispatcher

class DataflowRegistryTest {

    @Test
    fun getState() = transformTest {
        val registry = getTestRegistry(testDispatcher)
        val state = registry.getState(TestData)
        assertThat(state.value).isEqualTo(TestData(0))
        registry.dispose()
    }

    @Test
    fun getState_withInitialValue() = transformTest {
        var reduceCount = 0
        var sourceCount by mutableIntStateOf(10)
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        TestData.Companion::class to
                            Reducer.Factory {
                                object : Reducer<DataKey<TestData>, TestData> {
                                    @Composable
                                    override fun ReducerScope.reduce(
                                        key: DataKey<TestData>
                                    ): TestData {
                                        reduceCount++
                                        return TestData(sourceCount)
                                    }
                                }
                            }
                    ),
            )

        val state = registry.getState(TestData, initialValue = TestData(-1))
        assertThat(state.value).isEqualTo(TestData(-1))
        assertThat(reduceCount).isEqualTo(0)

        advance()
        assertThat(state.value).isEqualTo(TestData(10))
        assertThat(reduceCount).isEqualTo(1)

        sourceCount = 42
        advance()
        assertThat(state.value).isEqualTo(TestData(42))
        assertThat(reduceCount).isEqualTo(2)

        registry.dispose()
    }

    @Test
    fun getState_withInitialValue_activeReducer() = transformTest {
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(TestData.Companion::class to Reducer.Factory { TestReducer(TestData(42)) }),
            )

        val first = registry.getState(TestData)
        assertThat(first.value).isEqualTo(TestData(42))

        val second = registry.getState(TestData, initialValue = TestData(-1))
        assertThat(second.value).isEqualTo(TestData(42))

        registry.dispose()
    }

    @Test
    fun getState_updatesOnRecomposition() = transformTest {
        var sourceCount by mutableStateOf(1)
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        TestData.Companion::class to
                            Reducer.Factory {
                                object : Reducer<DataKey<TestData>, TestData> {
                                    @Composable
                                    override fun ReducerScope.reduce(
                                        key: DataKey<TestData>
                                    ): TestData {
                                        return TestData(sourceCount)
                                    }
                                }
                            }
                    ),
            )

        val state = registry.getState(TestData)
        assertThat(state.value).isEqualTo(TestData(1))

        sourceCount = 42
        advance()
        assertThat(state.value).isEqualTo(TestData(42))

        registry.dispose()
    }

    @Test
    fun getState_primitiveAndGenericOutputs_doNotCollide() = transformTest {
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                reducerFactories =
                    mapOf(
                        UsernameKey::class to
                            Reducer.Factory {
                                object : Reducer<UsernameKey, String> {
                                    @Composable
                                    override fun ReducerScope.reduce(key: UsernameKey) = "Alice"
                                }
                            },
                        RecentItemsKey::class to
                            Reducer.Factory {
                                object : Reducer<RecentItemsKey, List<String>> {
                                    @Composable
                                    override fun ReducerScope.reduce(key: RecentItemsKey) =
                                        listOf("a", "b")
                                }
                            },
                        FeaturedItemsKey::class to
                            Reducer.Factory {
                                object : Reducer<FeaturedItemsKey, List<String>> {
                                    @Composable
                                    override fun ReducerScope.reduce(key: FeaturedItemsKey) =
                                        listOf("x", "y")
                                }
                            },
                    ),
            )

        val username = registry.getState(UsernameKey)
        val recent = registry.getState(RecentItemsKey)
        val featured = registry.getState(FeaturedItemsKey)

        assertThat(username.value).isEqualTo("Alice")
        assertThat(recent.value).containsExactly("a", "b").inOrder()
        assertThat(featured.value).containsExactly("x", "y").inOrder()

        registry.dispose()
    }

    @Test
    fun getState_activeReducer() = transformTest {
        var createCount = 0
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = null,
                reducerFactories =
                    mapOf(
                        TestData.Companion::class to
                            Reducer.Factory {
                                createCount++
                                TestReducer()
                            }
                    ),
            )
        val first: TestData = registry.getState(TestData).value
        val second: TestData = registry.getState(TestData).value
        assertThat(first).isEqualTo(TestData(0))
        assertThat(second).isEqualTo(TestData(0))
        assertThat(createCount).isEqualTo(1)
        registry.dispose()
    }

    @Test
    fun getState_withParameterizedKey_passesKeyAndIsolatesActiveReducers() = transformTest {
        var createCount = 0
        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = null,
                reducerFactories =
                    mapOf(
                        ParameterizedTestKey::class to
                            Reducer.Factory {
                                createCount++
                                ParameterizedTestReducer()
                            }
                    ),
            )

        val state1 = registry.getState(ParameterizedTestKey(count = 10))
        val state2 = registry.getState(ParameterizedTestKey(count = 20))

        assertThat(state1.value).isEqualTo(TestData(10))
        assertThat(state2.value).isEqualTo(TestData(20))
        assertThat(createCount).isEqualTo(2)

        // Requesting an equal key reuses the active reducer for that key
        val state1Again = registry.getState(ParameterizedTestKey(count = 10))
        assertThat(state1Again.value).isEqualTo(TestData(10))
        assertThat(createCount).isEqualTo(2)

        registry.dispose()
    }

    @Test
    fun getState_dispose_deactivatesReducerWhenAllReferencesDisposed() = transformTest {
        var createCount = 0
        var disposeCount = 0
        var sourceCount by mutableStateOf(1)

        val registry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = null,
                reducerFactories =
                    mapOf(
                        TestData.Companion::class to
                            Reducer.Factory {
                                createCount++
                                object : Reducer<DataKey<TestData>, TestData> {
                                    @Composable
                                    override fun ReducerScope.reduce(
                                        key: DataKey<TestData>
                                    ): TestData {
                                        DisposableEffect(Unit) { onDispose { disposeCount++ } }
                                        return TestData(sourceCount)
                                    }
                                }
                            }
                    ),
            )

        val state1 = registry.getState(TestData)
        val state2 = registry.getState(TestData)

        assertThat(createCount).isEqualTo(1)
        assertThat(disposeCount).isEqualTo(0)
        assertThat(state1.value).isEqualTo(TestData(1))
        assertThat(state2.value).isEqualTo(TestData(1))

        // Disposing the first reference keeps the reducer active because state2 is still active
        state1.dispose()
        // Disposing state1 again is idempotent and must not decrement references a second time
        state1.dispose()
        advance()
        assertThat(disposeCount).isEqualTo(0)

        sourceCount = 2
        advance()
        assertThat(state2.value).isEqualTo(TestData(2))

        // Disposing the last reference deactivates and removes the reducer
        state2.dispose()
        advance()
        assertThat(disposeCount).isEqualTo(1)

        // Requesting state again creates a new active reducer instance
        val state3 = registry.getState(TestData)
        assertThat(createCount).isEqualTo(2)
        assertThat(state3.value).isEqualTo(TestData(2))

        registry.dispose()
    }

    @Test
    fun parentRegistry_delegatesGetState() = transformTest {
        val parentReducer = TestReducer(value = TestData(42))
        val parentRegistry =
            getTestRegistry(
                testDispatcher,
                mapOf(TestData.Companion::class to Reducer.Factory { parentReducer }),
            )
        val childRegistry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = parentRegistry,
                reducerFactories = emptyMap(),
            )

        val state = childRegistry.getState(TestData)
        assertThat(state.value).isEqualTo(TestData(42))

        parentRegistry.dispose()
        assertThrows<IllegalStateException> { childRegistry.getState(TestData) }
            .hasMessageThat()
            .contains("Parent registry is closed")

        childRegistry.dispose()
    }

    @Test
    fun parentRegistry_delegatesGetState_withInitialValue() = transformTest {
        var reduceCount = 0
        val parentRegistry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    reduceCount++
                                    return TestData(42)
                                }
                            }
                        }
                ),
            )
        val childRegistry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = parentRegistry,
                reducerFactories = emptyMap(),
            )

        val state = childRegistry.getState(TestData, initialValue = TestData(-1))
        assertThat(state.value).isEqualTo(TestData(-1))
        assertThat(reduceCount).isEqualTo(0)

        advance()
        assertThat(state.value).isEqualTo(TestData(42))
        assertThat(reduceCount).isEqualTo(1)

        childRegistry.dispose()
        parentRegistry.dispose()
    }

    @Test
    fun getState_notFound() = transformTest {
        val registry = getTestRegistry(testDispatcher, emptyMap())
        assertThrows<IllegalStateException> { registry.getState(UnregisteredKey) }
            .hasMessageThat()
            .startsWith("No reducer for")
        registry.dispose()
    }

    @Test
    fun throwsWhenRegistryIsClosed() = transformTest {
        val registry = getTestRegistry(testDispatcher)
        registry.dispose()

        assertThrows<IllegalStateException> { registry.getState(TestData) }
            .hasMessageThat()
            .contains("Registry is closed")
    }

    @Test
    fun idempotentClose() = transformTest {
        val registry = getTestRegistry(testDispatcher)
        registry.dispose()
        registry.dispose()
    }

    @Test
    fun sendEvent_matchExactOrSubtype() = transformTest {
        val received = mutableListOf<ParentEvent>()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    var total by remember { mutableIntStateOf(0) }
                                    EventEffect<ParentEvent> { event ->
                                        received.add(event)
                                        total += event.value
                                    }
                                    return TestData(total)
                                }
                            }
                        }
                ),
            )

        val state = registry.getState(TestData)
        advance()

        val parentEvent = ParentEvent(2)
        val childEvent = ChildSubEvent(5)
        registry.sendEvent(TestData, parentEvent)
        registry.sendEvent(TestData, childEvent)
        advance()

        assertThat(received).containsExactly(parentEvent, childEvent).inOrder()
        assertThat(state.value).isEqualTo(TestData(7))
        registry.dispose()
    }

    @Test
    fun eventEffect_withKClass_handlesMatchingEvent() = transformTest {
        val received = mutableListOf<ParentEvent>()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    var total by remember { mutableIntStateOf(0) }
                                    EventEffect(ParentEvent::class) { event ->
                                        received.add(event)
                                        total += event.value
                                    }
                                    return TestData(total)
                                }
                            }
                        }
                ),
            )

        val state = registry.getState(TestData)
        advance()

        val parentEvent = ParentEvent(3)
        val childEvent = ChildSubEvent(4)
        registry.sendEvent(TestData, parentEvent)
        registry.sendEvent(TestData, childEvent)
        registry.sendEvent(TestData, UnrelatedEvent)
        advance()

        assertThat(received).containsExactly(parentEvent, childEvent).inOrder()
        assertThat(state.value).isEqualTo(TestData(7))
        registry.dispose()
    }

    @Test
    fun sendEvent_withInitialValue_handlesOnlyAfterInitialComposition() = transformTest {
        val received = mutableListOf<ParentEvent>()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    var total by remember { mutableIntStateOf(0) }
                                    EventEffect<ParentEvent> { event ->
                                        received.add(event)
                                        total += event.value
                                    }
                                    return TestData(total)
                                }
                            }
                        }
                ),
            )

        val state = registry.getState(TestData, initialValue = TestData(-1))
        assertThat(state.value).isEqualTo(TestData(-1))

        // Before initial asynchronous composition completes, no handler is registered yet.
        registry.sendEvent(TestData, ParentEvent(5))
        assertThat(received).isEmpty()
        assertThat(state.value).isEqualTo(TestData(-1))

        // Complete initial composition, then send an event.
        advance()
        assertThat(state.value).isEqualTo(TestData(0))
        assertThat(received).isEmpty()

        val afterCompositionEvent = ParentEvent(7)
        registry.sendEvent(TestData, afterCompositionEvent)
        advance()
        assertThat(received).containsExactly(afterCompositionEvent)
        assertThat(state.value).isEqualTo(TestData(7))
        registry.dispose()
    }

    @Test
    fun sendEvent_prioritizesExactMatchOverSupertype() = transformTest {
        val calls = mutableListOf<String>()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    EventEffect<ParentEvent> { calls.add("parent:${it.value}") }
                                    EventEffect<ChildSubEvent> { calls.add("child:${it.value}") }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        registry.getState(TestData)
        advance()

        registry.sendEvent(TestData, ChildSubEvent(1))
        registry.sendEvent(TestData, ParentEvent(2))
        registry.sendEvent(TestData, GrandChildSubEvent(3))
        // ChildEvent hits exact match; ParentEvent hits exact match; GrandChildEvent has no exact
        // match so it falls back to the first matching supertype registered (ParentEvent).
        assertThat(calls).containsExactly("child:1", "parent:2", "parent:3").inOrder()
        registry.dispose()
    }

    @Test
    fun sendEvent_handledByFirstRegisteredDuplicateHandler() = transformTest {
        val calls = mutableListOf<String>()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    EventEffect<ParentEvent> { calls.add("first") }
                                    EventEffect<ParentEvent> { calls.add("second") }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        registry.getState(TestData)
        advance()

        registry.sendEvent(TestData, ParentEvent(1))
        assertThat(calls).containsExactly("first")
        registry.dispose()
    }

    @Test
    fun sendEvent_unhandledEvent_doesNotInvokeHandlers() = transformTest {
        var handledCount = 0
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    EventEffect<ParentEvent> { handledCount++ }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        registry.getState(TestData)
        advance()

        registry.sendEvent(TestData, UnrelatedEvent)
        assertThat(handledCount).isEqualTo(0)
        registry.dispose()
    }

    @Test
    fun sendEvent_inactiveOrUnregisteredKey_doesNotActivateReducer() = transformTest {
        var createCount = 0
        var handledCount = 0
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            createCount++
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    EventEffect<ParentEvent> { handledCount++ }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        registry.sendEvent(TestData, ParentEvent(1))
        assertThat(createCount).isEqualTo(0)
        assertThat(handledCount).isEqualTo(0)
        registry.sendEvent(UnregisteredKey, ParentEvent(1))
        assertThat(handledCount).isEqualTo(0)
        registry.dispose()
    }

    @Test
    fun sendEvent_delegatesToParentRegistry() = transformTest {
        val parentRegistry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    var total by remember { mutableIntStateOf(0) }
                                    EventEffect<ParentEvent> { total += it.value }
                                    return TestData(total)
                                }
                            }
                        }
                ),
            )
        val childRegistry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = parentRegistry,
                reducerFactories = emptyMap(),
            )
        val secondChildRegistry =
            DataflowRegistry(
                coroutineContext = testDispatcher,
                parent = parentRegistry,
                reducerFactories = emptyMap(),
            )

        childRegistry.sendEvent(TestData, ParentEvent(1))

        val state = childRegistry.getState(TestData)
        advance()
        assertThat(state.value).isEqualTo(TestData(0))

        childRegistry.sendEvent(TestData, ParentEvent(5))
        advance()
        assertThat(state.value).isEqualTo(TestData(5))

        // A disposed child registry does not dispatch even while the parent registry remains active
        secondChildRegistry.dispose()
        secondChildRegistry.sendEvent(TestData, ParentEvent(2))
        parentRegistry.sendEvent(TestData, ParentEvent(3))
        advance()
        assertThat(state.value).isEqualTo(TestData(8))

        // Once the parent registry is disposed, delegating through an active child has no effect
        parentRegistry.dispose()
        childRegistry.sendEvent(TestData, ParentEvent(4))
        assertThat(state.value).isEqualTo(TestData(8))
        childRegistry.dispose()
    }

    @Test
    fun sendEvent_refreshesCapturedLambdaOnRecompositionWithoutReordering() = transformTest {
        var multiplier by mutableIntStateOf(1)
        val calls = mutableIntListOf()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    val currentMultiplier = multiplier
                                    EventEffect<ParentEvent> {
                                        calls.add(it.value * currentMultiplier)
                                    }
                                    EventEffect<ParentEvent> { calls.add(-1) }
                                    return TestData(currentMultiplier)
                                }
                            }
                        }
                ),
            )

        registry.getState(TestData)
        advance()

        registry.sendEvent(TestData, ParentEvent(3))
        multiplier = 10
        advance()
        registry.sendEvent(TestData, ParentEvent(3))

        assertThat(calls).isEqualTo(intListOf(3, 30))
        registry.dispose()
    }

    @Test
    fun sendEvent_conditionalHandler_unregistersWhenLeavingComposition() = transformTest {
        var enabled by mutableStateOf(true)
        var count = 0
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    if (enabled) {
                                        EventEffect<ParentEvent> { count += it.value }
                                    }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        registry.getState(TestData)
        advance()

        registry.sendEvent(TestData, ParentEvent(4))
        assertThat(count).isEqualTo(4)

        enabled = false
        advance()

        registry.sendEvent(TestData, ParentEvent(4))
        assertThat(count).isEqualTo(4)
        registry.dispose()
    }

    @Test
    fun sendEvent_afterStateOrRegistryDispose_stopsHandlingImmediately() = transformTest {
        var handledCount = 0
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    EventEffect<ParentEvent> { handledCount++ }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        val state = registry.getState(TestData)
        advance()
        registry.sendEvent(TestData, ParentEvent(1))
        assertThat(handledCount).isEqualTo(1)

        // Immediately stops receiving events once the last reference is disposed, even before
        // advance() runs composition cleanup.
        state.dispose()
        registry.sendEvent(TestData, ParentEvent(1))
        assertThat(handledCount).isEqualTo(1)

        registry.getState(TestData)
        advance()
        registry.sendEvent(TestData, ParentEvent(1))
        assertThat(handledCount).isEqualTo(2)

        registry.dispose()
        registry.sendEvent(TestData, ParentEvent(1))
        assertThat(handledCount).isEqualTo(2)
    }

    @Test
    fun sendEvent_parameterizedKeys_isolatesHandlers() = transformTest {
        val handledBy = mutableIntListOf()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    ParameterizedTestKey::class to
                        Reducer.Factory {
                            object : Reducer<ParameterizedTestKey, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(
                                    key: ParameterizedTestKey
                                ): TestData {
                                    EventEffect<ParentEvent> { handledBy.add(key.count) }
                                    return TestData(key.count)
                                }
                            }
                        }
                ),
            )

        registry.getState(ParameterizedTestKey(10))
        registry.getState(ParameterizedTestKey(20))
        advance()

        registry.sendEvent(ParameterizedTestKey(20), ParentEvent(1))
        assertThat(handledBy).isEqualTo(intListOf(20))
        registry.dispose()
    }

    @Test
    fun sendEvent_fromReducerScope_doesNotDispatchToSelf() = transformTest {
        val log = mutableListOf<String>()
        lateinit var dispatchFromScope: (Any) -> Unit
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    EventEffect<ParentEvent> { event ->
                                        log.add("parent:${event.value}")
                                        sendEvent(ParentEvent(event.value + 1))
                                        sendEvent(FollowUpEvent(event.value * 2))
                                    }
                                    EventEffect<FollowUpEvent> { event ->
                                        log.add("followup:${event.value}")
                                    }
                                    LaunchedEffect(Unit) {
                                        sendEvent(ParentEvent(5))
                                        sendEvent(FollowUpEvent(10))
                                    }
                                    dispatchFromScope = { event -> sendEvent(event) }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        registry.getState(TestData)
        advance()

        // LaunchedEffect calls to ReducerScope.sendEvent must not invoke this reducer's handlers.
        assertThat(log).isEmpty()

        // Callback calls to ReducerScope.sendEvent must not invoke this reducer's handlers.
        dispatchFromScope(ParentEvent(3))
        dispatchFromScope(FollowUpEvent(6))
        assertThat(log).isEmpty()

        // Registry-level sendEvent delivers to this reducer, while its internal sendEvent calls
        // neither recurse nor invoke sibling handlers on the same reducer.
        registry.sendEvent(TestData, ParentEvent(3))
        assertThat(log).containsExactly("parent:3")
        registry.dispose()
    }

    @Test
    fun sendEvent_arbitraryAnyType_dispatchesWithoutMarkerInterface() = transformTest {
        val received = mutableListOf<String>()
        val registry =
            getTestRegistry(
                testDispatcher,
                mapOf(
                    TestData.Companion::class to
                        Reducer.Factory {
                            object : Reducer<DataKey<TestData>, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
                                    EventEffect<String> { event -> received.add(event) }
                                    return TestData(0)
                                }
                            }
                        }
                ),
            )

        registry.getState(TestData)
        advance()

        registry.sendEvent(TestData, "hello")
        registry.sendEvent(TestData, 123)
        assertThat(received).containsExactly("hello")
        registry.dispose()
    }

    private fun getTestRegistry(
        testDispatcher: TestDispatcher,
        reducerFactories: Map<KClass<out DataKey<*>>, Reducer.Factory<*, *>> =
            mapOf(TestData.Companion::class to Reducer.Factory { TestReducer() }),
    ) =
        DataflowRegistry(
            coroutineContext = testDispatcher,
            parent = null,
            reducerFactories = reducerFactories,
        )

    private data class TestData(val count: Int) {
        companion object : DataKey<TestData>
    }

    private data class ParameterizedTestKey(val count: Int) : DataKey<TestData>

    private data object UsernameKey : DataKey<String>

    private data object RecentItemsKey : DataKey<List<String>>

    private data object FeaturedItemsKey : DataKey<List<String>>

    private data object UnregisteredKey : DataKey<String>

    private open class ParentEvent(val value: Int)

    private open class ChildSubEvent(value: Int) : ParentEvent(value)

    private class GrandChildSubEvent(value: Int) : ChildSubEvent(value)

    private data class FollowUpEvent(val value: Int)

    private data object UnrelatedEvent

    private class TestReducer(private val value: TestData = TestData(0)) :
        Reducer<DataKey<TestData>, TestData> {
        @Composable
        override fun ReducerScope.reduce(key: DataKey<TestData>): TestData {
            return value
        }
    }

    private class ParameterizedTestReducer : Reducer<ParameterizedTestKey, TestData> {
        @Composable
        override fun ReducerScope.reduce(key: ParameterizedTestKey): TestData {
            return TestData(key.count)
        }
    }
}
