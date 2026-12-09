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

package androidx.compose.ui.test

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.TestMode
import androidx.compose.ui.test.v2.AndroidComposeUiTestEnvironment
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TestModeTest {

    @Test
    fun isInTestMode_isTrue() = runComposeUiTest {
        var isTestMode: Boolean? = null
        setContent { isTestMode = TestMode.isInTestMode() }

        runOnIdle { assertThat(isTestMode).isTrue() }
    }

    @Test
    fun testMode_isPresentInEffectContext() = runComposeUiTest {
        var testMode: TestMode? = null
        setContent { LaunchedEffect(Unit) { testMode = coroutineContext[TestMode.Key] } }

        runOnIdle { assertThat(testMode).isSameInstanceAs(TestMode.Default) }
    }

    @Test
    fun isInTestMode_isTrue_forContentNotSetByTest() =
        runAndroidComposeUiTest<ComponentActivity> {
            var isTestMode: Boolean? = null
            runOnUiThread {
                val activity = activity!!
                val composeView = ComposeView(activity)
                composeView.setContent { isTestMode = TestMode.isInTestMode() }
                activity.setContentView(composeView)
            }

            runOnIdle { assertThat(isTestMode).isTrue() }
        }

    @Test
    fun isInTestMode_isTrue_inPopup() = runComposeUiTest {
        var isTestMode: Boolean? = null
        var isNodeInTestMode: Boolean? = null
        setContent {
            Popup {
                isTestMode = TestMode.isInTestMode()
                Box(
                    Modifier.size(10.dp)
                        .then(
                            TestModeReaderElement { isNodeInTestMode = TestMode.isInTestMode(it) }
                        )
                )
            }
        }

        runOnIdle {
            assertThat(isTestMode).isTrue()
            assertThat(isNodeInTestMode).isTrue()
        }
    }

    @Test
    fun isInTestMode_isTrue_inDialog() = runComposeUiTest {
        var isTestMode: Boolean? = null
        var isNodeInTestMode: Boolean? = null
        setContent {
            Dialog(onDismissRequest = {}) {
                isTestMode = TestMode.isInTestMode()
                Box(
                    Modifier.size(10.dp)
                        .then(
                            TestModeReaderElement { isNodeInTestMode = TestMode.isInTestMode(it) }
                        )
                )
            }
        }

        runOnIdle {
            assertThat(isTestMode).isTrue()
            assertThat(isNodeInTestMode).isTrue()
        }
    }

    @Test
    fun isInTestMode_isTrue_inModifierNode() = runComposeUiTest {
        var isTestMode: Boolean? = null
        setContent {
            Box(
                Modifier.size(10.dp)
                    .then(TestModeReaderElement { isTestMode = TestMode.isInTestMode(it) })
            )
        }

        runOnIdle { assertThat(isTestMode).isTrue() }
    }

    @Test
    fun isInTestMode_isTrue_afterRecomposerIsRecreated() {
        var scenario: ActivityScenario<ComponentActivity>? = null
        val environment = AndroidComposeUiTestEnvironment { scenario?.getActivity() }
        return environment.runTest {
            scenario = ActivityScenario.launch(ComponentActivity::class.java)
            scenario.use {
                environment.cancelAndRecreateRecomposer()
                var isTestMode: Boolean? = null
                setContent { isTestMode = TestMode.isInTestMode() }

                runOnIdle { assertThat(isTestMode).isTrue() }
            }
        }
    }

    @Test
    fun testMode_canBeDisabledThroughEffectContext() {
        val foo = FooTestMode(isFooDisabled = true)
        runComposeUiTest(ComposeUiTestConfig(effectContext = TestMode.Disabled + foo)) {
            var isTestMode: Boolean? = null
            var current: TestMode? = TestMode.Disabled
            var currentFoo: FooTestMode? = foo
            var nodeTestMode: TestMode? = TestMode.Disabled
            var nodeFoo: FooTestMode? = foo
            setContent {
                isTestMode = TestMode.isInTestMode()
                current = TestMode.current()
                currentFoo = TestMode.current(FooTestMode)
                Box(
                    Modifier.size(10.dp)
                        .then(
                            TestModeReaderElement {
                                nodeTestMode = TestMode.current(it)
                                nodeFoo = TestMode.current(it, FooTestMode)
                            }
                        )
                )
            }

            runOnIdle {
                assertThat(isTestMode).isFalse()
                assertThat(current).isNull()
                assertThat(currentFoo).isNull()
                assertThat(nodeTestMode).isNull()
                assertThat(nodeFoo).isNull()
            }
        }
    }

    @Test
    fun currentTestMode_returnsTestModeOfEffectContext() {
        val testMode = object : TestMode {}
        runComposeUiTest(ComposeUiTestConfig(effectContext = testMode)) {
            var current: TestMode? = null
            setContent { current = TestMode.current() }

            runOnIdle { assertThat(current).isSameInstanceAs(testMode) }
        }
    }

    @Test
    fun currentTestMode_inModifierNode_returnsTestModeOfEffectContext() {
        val testMode = object : TestMode {}
        runComposeUiTest(ComposeUiTestConfig(effectContext = testMode)) {
            var current: TestMode? = null
            setContent {
                Box(
                    Modifier.size(10.dp)
                        .then(TestModeReaderElement { current = TestMode.current(it) })
                )
            }

            runOnIdle { assertThat(current).isSameInstanceAs(testMode) }
        }
    }

    @Test
    fun keyedTestElements_composeWithoutClobberingDefaultTestMode() {
        val foo = FooTestMode(isFooDisabled = true)
        val bar = BarTestMode(isBarDisabled = true)
        runComposeUiTest(ComposeUiTestConfig(effectContext = foo + bar)) {
            var isTestMode: Boolean? = null
            var current: TestMode? = null
            var currentFoo: FooTestMode? = null
            var currentBar: BarTestMode? = null
            var nodeFoo: FooTestMode? = null
            var nodeBar: BarTestMode? = null
            setContent {
                isTestMode = TestMode.isInTestMode()
                current = TestMode.current()
                currentFoo = TestMode.current(FooTestMode)
                currentBar = TestMode.current(BarTestMode)
                Box(
                    Modifier.size(10.dp)
                        .then(
                            TestModeReaderElement {
                                nodeFoo = TestMode.current(it, FooTestMode)
                                nodeBar = TestMode.current(it, BarTestMode)
                            }
                        )
                )
            }

            runOnIdle {
                assertThat(isTestMode).isTrue()
                assertThat(current).isSameInstanceAs(TestMode.Default)
                assertThat(currentFoo).isSameInstanceAs(foo)
                assertThat(currentBar).isSameInstanceAs(bar)
                assertThat(nodeFoo).isSameInstanceAs(foo)
                assertThat(nodeBar).isSameInstanceAs(bar)
            }
        }
    }

    @Test
    fun testMode_isAbsent_outsideComposeUiTest() =
        runAndroidComposeUiTest<ComponentActivity> {
            val foo = FooTestMode(isFooDisabled = true)
            val recomposer = Recomposer(EmptyCoroutineContext + foo)
            var isTestMode: Boolean? = null
            var current: TestMode? = TestMode.Default
            var currentFoo: FooTestMode? = foo
            var isNodeInTestMode: Boolean? = null
            var nodeFoo: FooTestMode? = foo
            try {
                runOnUiThread {
                    val activity = activity!!
                    val composeView = ComposeView(activity)
                    composeView.setParentCompositionContext(recomposer)
                    composeView.setContent {
                        isTestMode = TestMode.isInTestMode()
                        current = TestMode.current()
                        currentFoo = TestMode.current(FooTestMode)
                        Box(
                            Modifier.size(10.dp)
                                .then(
                                    TestModeReaderElement {
                                        isNodeInTestMode = TestMode.isInTestMode(it)
                                        nodeFoo = TestMode.current(it, FooTestMode)
                                    }
                                )
                        )
                    }
                    activity.setContentView(composeView)
                }

                runOnIdle {
                    assertThat(isTestMode).isFalse()
                    assertThat(current).isNull()
                    assertThat(currentFoo).isNull()
                    assertThat(isNodeInTestMode).isFalse()
                    assertThat(nodeFoo).isNull()
                }
            } finally {
                recomposer.cancel()
            }
        }

    @Test
    fun currentTestMode_throws_onUnattachedNode() {
        val node = object : Modifier.Node() {}

        assertThrows(IllegalStateException::class.java) { TestMode.current(node) }
        assertThrows(IllegalStateException::class.java) { TestMode.current(node, FooTestMode) }
        assertThrows(IllegalStateException::class.java) { TestMode.isInTestMode(node) }
    }

    @Test
    fun currentTestMode_throws_onDetachedNode() = runComposeUiTest {
        var show by mutableStateOf(true)
        var capturedNode: DelegatableNode? = null
        setContent {
            if (show) {
                Box(Modifier.size(10.dp).then(TestModeReaderElement { capturedNode = it }))
            }
        }

        waitForIdle()
        val node = capturedNode!!
        assertThat(TestMode.isInTestMode(node)).isTrue()

        show = false
        waitForIdle()

        assertThat(node.node.isAttached).isFalse()
        assertThrows(IllegalStateException::class.java) { TestMode.current(node) }
        assertThrows(IllegalStateException::class.java) { TestMode.current(node, FooTestMode) }
        assertThrows(IllegalStateException::class.java) { TestMode.isInTestMode(node) }
    }

    /** Test flags that one library adds. */
    private class FooTestMode(val isFooDisabled: Boolean = false) :
        AbstractCoroutineContextElement(Key), TestMode.Element {
        companion object Key : CoroutineContext.Key<FooTestMode>
    }

    /** Test flags that another library adds. */
    private class BarTestMode(val isBarDisabled: Boolean = false) :
        AbstractCoroutineContextElement(Key), TestMode.Element {
        companion object Key : CoroutineContext.Key<BarTestMode>
    }

    /** Calls [onAttach] with the node when it's attached. */
    private class TestModeReaderElement(val onAttach: (DelegatableNode) -> Unit) :
        ModifierNodeElement<TestModeReaderNode>() {
        override fun create() = TestModeReaderNode(onAttach)

        override fun update(node: TestModeReaderNode) {
            node.onAttachCallback = onAttach
        }

        override fun hashCode(): Int = onAttach.hashCode()

        override fun equals(other: Any?): Boolean =
            other is TestModeReaderElement && other.onAttach === onAttach
    }

    private class TestModeReaderNode(var onAttachCallback: (DelegatableNode) -> Unit) :
        Modifier.Node() {
        override fun onAttach() {
            onAttachCallback(this)
        }
    }
}
