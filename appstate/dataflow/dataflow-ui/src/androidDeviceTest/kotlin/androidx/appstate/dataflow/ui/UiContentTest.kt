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

package androidx.appstate.dataflow.ui

import android.os.Looper
import androidx.appstate.dataflow.DataKey
import androidx.appstate.dataflow.DataflowRegistry
import androidx.appstate.dataflow.LocalDataflowRegistry
import androidx.appstate.dataflow.Reducer
import androidx.appstate.dataflow.ReducerScope
import androidx.appstate.dataflow.dsl.dataOf
import androidx.appstate.dataflow.dsl.reducerFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UiContentTest {

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun observesDataAndRecomposesOnUpdate() {
        var sourceCount by mutableIntStateOf(1)
        val registry = createTestRegistry(TestData.Companion::class) { TestData(sourceCount) }

        val observedData = mutableListOf<TestData>()
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                UiContent(TestData, initialValue = TestData(0)) { data ->
                    observedData.add(data)
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(observedData.first()).isEqualTo(TestData(0))
        assertThat(observedData.last()).isEqualTo(TestData(1))

        sourceCount = 42
        composeTestRule.waitForIdle()
        assertThat(observedData.last()).isEqualTo(TestData(42))

        registry.dispose()
    }

    @Test
    fun withParameterizedKey_passesKeyAndSwitchesActiveReducerOnKeyChange() {
        val createdInputs = mutableListOf<Int>()
        val disposedInputs = mutableListOf<Int>()
        val registry =
            createTestRegistry(InputTestKey::class) { key ->
                DisposableEffect(key.input) {
                    createdInputs.add(key.input)
                    onDispose { disposedInputs.add(key.input) }
                }
                TestData(key.input)
            }

        var currentInput by mutableIntStateOf(10)
        var latestData: TestData? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                UiContent(InputTestKey(currentInput), initialValue = TestData(0)) { data ->
                    latestData = data
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(latestData).isEqualTo(TestData(10))
        assertThat(createdInputs).containsExactly(10)
        assertThat(disposedInputs).isEmpty()

        // Changing key switches to a new active reducer and disposes the previous one
        currentInput = 20
        composeTestRule.waitForIdle()
        assertThat(latestData).isEqualTo(TestData(20))
        assertThat(createdInputs).containsExactly(10, 20)
        assertThat(disposedInputs).containsExactly(10)

        registry.dispose()
    }

    @Test
    fun disposesActiveReducerWhenLeavingComposition() {
        var disposeCount = 0
        val registry =
            createTestRegistry(TestData.Companion::class) {
                DisposableEffect(Unit) { onDispose { disposeCount++ } }
                TestData(1)
            }

        var showContent by mutableStateOf(true)
        var latestData: TestData? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                if (showContent) {
                    UiContent(key = TestData, initialValue = TestData(0)) { data ->
                        latestData = data
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(latestData).isEqualTo(TestData(1))
        assertThat(disposeCount).isEqualTo(0)

        showContent = false
        composeTestRule.waitForIdle()
        assertThat(disposeCount).isEqualTo(1)

        registry.dispose()
    }

    @Test
    fun getInitialValueAndRecomposesFromUpstreamReducer() {
        val registry =
            DataflowRegistry(
                coroutineContext = Dispatchers.Default,
                reducerFactories =
                    mapOf(
                        UpstreamKey::class to reducerFactory { _: UpstreamKey -> 21 },
                        TestData.Companion::class to
                            reducerFactory(dataOf(UpstreamKey)) { _: TestData.Companion, value ->
                                TestData(value * 2)
                            },
                    ),
            )

        var latestData: TestData? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                UiContent(TestData, initialValue = TestData(-1)) { data -> latestData = data }
            }
        }

        composeTestRule.waitUntil { latestData == TestData(42) }
        assertThat(latestData).isEqualTo(TestData(42))

        registry.dispose()
    }

    @Test
    fun uiContent_withBackgroundDispatcher_doesNotBlockMainThread() {
        val reducerStarted = CountDownLatch(1)
        val releaseReducer = CountDownLatch(1)
        val reducerRanOnMainThread = AtomicBoolean(true)
        val registry =
            DataflowRegistry(
                coroutineContext = Dispatchers.Default,
                reducerFactories =
                    mapOf(
                        TestData.Companion::class to
                            reducerFactory { _: TestData.Companion ->
                                reducerRanOnMainThread.set(
                                    Looper.myLooper() == Looper.getMainLooper()
                                )
                                reducerStarted.countDown()
                                releaseReducer.await(5, TimeUnit.SECONDS)
                                TestData(42)
                            }
                    ),
            )

        try {
            var latestData: TestData? = null
            composeTestRule.setContent {
                CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                    UiContent(TestData, initialValue = TestData(-1)) { data -> latestData = data }
                }
            }

            // Main thread renders initialValue immediately and remains responsive while the
            // reducer is blocked on Dispatchers.Default.
            assertThat(reducerStarted.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(reducerRanOnMainThread.get()).isFalse()

            // make sure main thread operation is going through
            var mainThreadResponded = false
            composeTestRule.runOnIdle { mainThreadResponded = true }
            assertThat(mainThreadResponded).isTrue()

            assertThat(latestData).isEqualTo(TestData(-1))

            // Unblock the background reducer and verify UiContent recomposes with its output.
            releaseReducer.countDown()
            composeTestRule.waitUntil { latestData == TestData(42) }
            assertThat(latestData).isEqualTo(TestData(42))
        } finally {
            releaseReducer.countDown()
            registry.dispose()
        }
    }

    @Test
    fun sendEvent_withBackgroundDispatcher_doesNotBlockMainThread() {
        val recompositionStarted = CountDownLatch(1)
        val releaseRecomposition = CountDownLatch(1)
        val recompositionRanOnMainThread = AtomicBoolean(true)
        val registry =
            DataflowRegistry(
                coroutineContext = Dispatchers.Default,
                reducerFactories =
                    mapOf(
                        TestData.Companion::class to
                            reducerFactory { _: TestData.Companion ->
                                var total by remember { mutableIntStateOf(0) }
                                EventEffect<IncrementEvent> { event -> total += event.amount }
                                if (total > 0) {
                                    recompositionRanOnMainThread.set(
                                        Looper.myLooper() == Looper.getMainLooper()
                                    )
                                    recompositionStarted.countDown()
                                    releaseRecomposition.await(5, TimeUnit.SECONDS)
                                }
                                TestData(total)
                            }
                    ),
            )

        try {
            var latestData: TestData? = null
            lateinit var uiContentScope: UiContentScope
            composeTestRule.setContent {
                CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                    UiContent(TestData, initialValue = TestData(-1)) { data ->
                        uiContentScope = this
                        latestData = data
                    }
                }
            }

            // Wait for initial asynchronous composition on Dispatchers.Default to complete.
            composeTestRule.waitUntil { latestData == TestData(0) }
            assertThat(latestData).isEqualTo(TestData(0))

            // Dispatch event from the main thread; reducer recomposition runs on
            // Dispatchers.Default and must not block the main thread.
            composeTestRule.runOnIdle { uiContentScope.sendEvent(IncrementEvent(5)) }

            assertThat(recompositionStarted.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(recompositionRanOnMainThread.get()).isFalse()

            var mainThreadResponded = false
            composeTestRule.runOnIdle { mainThreadResponded = true }
            assertThat(mainThreadResponded).isTrue()
            // send event is still blocked by releaseRecomposition await
            assertThat(latestData).isEqualTo(TestData(0))

            // Unblock the background reducer and verify UiContent recomposes with the updated data.
            releaseRecomposition.countDown()
            composeTestRule.waitUntil { latestData == TestData(5) }
            assertThat(latestData).isEqualTo(TestData(5))
        } finally {
            releaseRecomposition.countDown()
            registry.dispose()
        }
    }

    @Test
    fun sendEvent_dispatchesToActiveReducerAndRecomposes() {
        val registry =
            createTestRegistry(TestData.Companion::class) {
                var total by remember { mutableIntStateOf(0) }
                EventEffect<IncrementEvent> { event -> total += event.amount }
                TestData(total)
            }

        var latestData: TestData? = null
        lateinit var uiScope: UiContentScope
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                UiContent(TestData, initialValue = TestData(-1)) { data ->
                    uiScope = this
                    latestData = data
                }
            }
        }

        composeTestRule.waitUntil { latestData == TestData(0) }
        assertThat(latestData).isEqualTo(TestData(0))

        composeTestRule.runOnIdle {
            uiScope.sendEvent(IncrementEvent(5))
            uiScope.sendEvent(UnhandledEvent)
        }
        composeTestRule.waitUntil { latestData == TestData(5) }
        assertThat(latestData).isEqualTo(TestData(5))

        registry.dispose()
    }

    @Test
    fun sendEvent_forwardsToUpstreamDependencyReducer() {
        val registry =
            DataflowRegistry(
                coroutineContext = AndroidUiDispatcher.Main,
                reducerFactories =
                    mapOf(
                        ParentCountKey::class to
                            reducerFactory { _: ParentCountKey ->
                                var count by remember { mutableIntStateOf(0) }
                                EventEffect<IncrementEvent> { event -> count += event.amount }
                                count
                            },
                        TestData.Companion::class to
                            reducerFactory(dataOf(ParentCountKey)) {
                                _: TestData.Companion,
                                parentCount ->
                                TestData(parentCount * 10)
                            },
                    ),
            )

        var latestData: TestData? = null
        lateinit var uiScope: UiContentScope
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                UiContent(TestData, initialValue = TestData(-1)) { data ->
                    uiScope = this
                    latestData = data
                }
            }
        }

        composeTestRule.waitUntil { latestData == TestData(0) }
        assertThat(latestData).isEqualTo(TestData(0))

        composeTestRule.runOnIdle { uiScope.sendEvent(IncrementEvent(3)) }
        composeTestRule.waitUntil { latestData == TestData(30) }
        assertThat(latestData).isEqualTo(TestData(30))

        registry.dispose()
    }

    @Test
    fun sendEvent_withParameterizedKey_switchesTargetOnKeyChange() {
        val registry =
            createTestRegistry(InputTestKey::class) { key ->
                var total by remember { mutableIntStateOf(key.input) }
                EventEffect<IncrementEvent> { event -> total += event.amount }
                TestData(total)
            }

        var currentInput by mutableIntStateOf(10)
        var latestData: TestData? = null
        lateinit var latestScope: UiContentScope
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                UiContent(InputTestKey(currentInput), initialValue = TestData(0)) { data ->
                    latestScope = this
                    latestData = data
                }
            }
        }

        composeTestRule.waitUntil { latestData == TestData(10) }
        val scopeFor10 = latestScope
        composeTestRule.runOnIdle { scopeFor10.sendEvent(IncrementEvent(5)) }
        composeTestRule.waitUntil { latestData == TestData(15) }
        assertThat(latestData).isEqualTo(TestData(15))

        currentInput = 20
        composeTestRule.waitUntil { latestData == TestData(20) }
        val scopeFor20 = latestScope
        composeTestRule.runOnIdle {
            scopeFor20.sendEvent(IncrementEvent(7))
            scopeFor10.sendEvent(IncrementEvent(1))
        }
        composeTestRule.waitUntil { latestData == TestData(27) }
        assertThat(latestData).isEqualTo(TestData(27))

        registry.dispose()
    }

    @Test
    fun sendEvent_afterLeavingComposition_stopsHandlingEvents() {
        var handledCount = 0
        val registry =
            createTestRegistry(TestData.Companion::class) {
                EventEffect<IncrementEvent> { handledCount++ }
                TestData(1)
            }

        var showContent by mutableStateOf(true)
        var latestData: TestData? = null
        lateinit var uiScope: UiContentScope
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDataflowRegistry provides registry) {
                if (showContent) {
                    UiContent(TestData, initialValue = TestData(0)) { data ->
                        uiScope = this
                        latestData = data
                    }
                }
            }
        }

        composeTestRule.waitUntil { latestData == TestData(1) }
        composeTestRule.runOnIdle { uiScope.sendEvent(IncrementEvent(1)) }
        assertThat(handledCount).isEqualTo(1)

        showContent = false
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { uiScope.sendEvent(IncrementEvent(1)) }
        assertThat(handledCount).isEqualTo(1)

        registry.dispose()
    }

    @Test
    fun uiContent_withoutLocalDataflowRegistry_throws() {
        assertThrows<IllegalStateException> {
                composeTestRule.setContent { UiContent(TestData, initialValue = TestData(0)) {} }
            }
            .hasMessageThat()
            .contains("No DataflowRegistry provided.")
    }

    @Test
    fun uiContent_withExplicitRegistry_observesDataAndDispatchesEvents() {
        val explicitRegistry =
            createTestRegistry(TestData.Companion::class) {
                var total by remember { mutableIntStateOf(10) }
                EventEffect<IncrementEvent> { event -> total += event.amount }
                TestData(total)
            }
        val localRegistry =
            createTestRegistry(TestData.Companion::class) {
                var total by remember { mutableIntStateOf(100) }
                EventEffect<IncrementEvent> { event -> total += event.amount }
                TestData(total)
            }

        var latestWithoutLocal: TestData? = null
        var latestWithLocal: TestData? = null
        lateinit var uiScope: UiContentScope
        composeTestRule.setContent {
            UiContent(TestData, initialValue = TestData(0), registry = explicitRegistry) { data ->
                latestWithoutLocal = data
            }
            CompositionLocalProvider(LocalDataflowRegistry provides localRegistry) {
                UiContent(TestData, initialValue = TestData(0), registry = explicitRegistry) { data
                    ->
                    uiScope = this
                    latestWithLocal = data
                }
            }
        }

        composeTestRule.waitUntil {
            latestWithoutLocal == TestData(10) && latestWithLocal == TestData(10)
        }
        assertThat(latestWithoutLocal).isEqualTo(TestData(10))
        assertThat(latestWithLocal).isEqualTo(TestData(10))

        composeTestRule.runOnIdle { uiScope.sendEvent(IncrementEvent(5)) }
        composeTestRule.waitUntil {
            latestWithoutLocal == TestData(15) && latestWithLocal == TestData(15)
        }
        assertThat(latestWithoutLocal).isEqualTo(TestData(15))
        assertThat(latestWithLocal).isEqualTo(TestData(15))

        explicitRegistry.dispose()
        localRegistry.dispose()
    }

    private fun <K : DataKey<TestData>> createTestRegistry(
        keyClass: KClass<K>,
        reduce: @Composable ReducerScope.(K) -> TestData,
    ): DataflowRegistry =
        DataflowRegistry(
            coroutineContext = AndroidUiDispatcher.Main,
            reducerFactories =
                mapOf(
                    keyClass to
                        Reducer.Factory {
                            object : Reducer<K, TestData> {
                                @Composable
                                override fun ReducerScope.reduce(key: K): TestData = reduce(key)
                            }
                        }
                ),
        )

    private data object UpstreamKey : DataKey<Int>

    private data class TestData(val count: Int) {
        companion object : DataKey<TestData>
    }

    private data object ParentCountKey : DataKey<Int>

    private data class InputTestKey(val input: Int) : DataKey<TestData>

    private data class IncrementEvent(val amount: Int)

    private data object UnhandledEvent
}
