/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.compose.ui.test.junit4

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.ComposeRootRegistry
import androidx.compose.ui.test.awaitComposeRoots
import androidx.compose.ui.test.runEspressoOnIdle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runners.model.Statement

@LargeTest
class ComposeRootRegistryTest {

    private val activityRule = ActivityScenarioRule(ComponentActivity::class.java)
    private val composeRootRegistry = ComposeRootRegistry()

    @get:Rule
    val testRule: RuleChain =
        RuleChain.outerRule { base, _ ->
                object : Statement() {
                    override fun evaluate() {
                        composeRootRegistry.withRegistry { base.evaluate() }
                    }
                }
            }
            .around(activityRule)

    private val onRegistrationChangedListener =
        object : ComposeRootRegistry.OnRegistrationChangedListener {
            val recordedChanges = mutableListOf<Pair<ViewRootForTest, Boolean>>()

            override fun onRegistrationChanged(composeRoot: ViewRootForTest, registered: Boolean) {
                recordedChanges.add(Pair(composeRoot, registered))
            }
        }

    @Before
    fun setUp() {
        assertThat(composeRootRegistry.getCreatedComposeRoots()).isEmpty()
        composeRootRegistry.addOnRegistrationChangedListener(onRegistrationChangedListener)
    }

    @Test
    fun registryIsSetUpAndEmpty() {
        assertThat(composeRootRegistry.isSetUp).isTrue()
        assertThat(composeRootRegistry.getCreatedComposeRoots()).isEmpty()
    }

    @Test
    fun registerComposeRoot() {
        activityRule.scenario.onActivity { activity ->
            // set the composable content and find a compose root
            activity.setContent {}
            val composeRoot = activity.findRootForTest()

            // Then it is registered
            assertThat(composeRootRegistry.getCreatedComposeRoots()).isEqualTo(setOf(composeRoot))
            assertThat(composeRootRegistry.getRegisteredComposeRoots())
                .isEqualTo(setOf(composeRoot))
            // And our listener was notified
            assertThat(onRegistrationChangedListener.recordedChanges)
                .isEqualTo(listOf(Pair(composeRoot, true)))
        }
    }

    @Test
    fun unregisterViewRoot() {
        activityRule.scenario.onActivity { activity ->
            // set the composable content and find a compose root
            activity.setContent {}
            val composeRoot = activity.findRootForTest()

            // And remove it from the hierarchy
            activity.setContentView(View(activity))

            // Then it is not registered now
            assertThat(composeRootRegistry.getRegisteredComposeRoots()).isEmpty()
            // But our listener was notified of addition and removal
            assertThat(onRegistrationChangedListener.recordedChanges)
                .isEqualTo(listOf(Pair(composeRoot, true), Pair(composeRoot, false)))
        }
    }

    @Test
    fun tearDownRegistry() {
        activityRule.scenario.onActivity { activity ->
            // set the composable content and find a compose root
            activity.setContent {}
            val composeRoot = activity.findRootForTest()

            // When we tear down the registry
            composeRootRegistry.tearDownRegistry()

            // Then the registry is empty
            assertThat(composeRootRegistry.getCreatedComposeRoots()).isEmpty()
            assertThat(composeRootRegistry.getRegisteredComposeRoots()).isEmpty()
            // And our listener was notified of addition and removal
            assertThat(onRegistrationChangedListener.recordedChanges)
                .isEqualTo(listOf(Pair(composeRoot, true), Pair(composeRoot, false)))
        }
    }

    @Test
    fun getCurrentOrPreTearDownRoots() {
        activityRule.scenario.onActivity { activity ->
            activity.setContent {}
            val composeRoot = activity.findRootForTest()

            // When registry is set up, it returns active roots
            assertThat(composeRootRegistry.getCurrentOrPreTearDownRoots())
                .isEqualTo(setOf(composeRoot))

            // When torn down, it returns the pre-teardown snapshot
            composeRootRegistry.tearDownRegistry()
            assertThat(composeRootRegistry.getCurrentOrPreTearDownRoots())
                .isEqualTo(setOf(composeRoot))

            // When cleared, it returns empty
            composeRootRegistry.clearRegisteredComposeRootsBeforeTearDown()
            assertThat(composeRootRegistry.getCurrentOrPreTearDownRoots()).isEmpty()
        }
    }

    @Test
    fun awaitComposeRoots_cancelledWhileWaiting_doesNotWaitForTimeout() {
        assertThat(composeRootRegistry.getRegisteredComposeRoots()).isEmpty()
        val enteredWait = CountDownLatch(1)
        val idleJob = Job()
        val canceller = thread {
            enteredWait.await()
            idleJob.cancel()
        }
        var cancelled = false
        try {
            activityRule.scenario.onActivity {
                // Post a message so mainQueue is non-idle on entry and triggers runMainThreadWork
                Handler(Looper.getMainLooper()).post {}
                val duration = measureTime {
                    try {
                        runBlocking(idleJob) {
                            composeRootRegistry.awaitComposeRoots {
                                runEspressoOnIdle()
                                enteredWait.countDown()
                            }
                        }
                    } catch (_: CancellationException) {
                        cancelled = true
                    }
                }
                assertThat(enteredWait.count).isEqualTo(0)
                assertThat(cancelled).isTrue()
                assertThat(duration).isLessThan(2.seconds)
            }
        } finally {
            enteredWait.countDown()
            canceller.join()
        }
    }
}

private fun Activity.findRootForTest(): ViewRootForTest {
    val viewGroup = findViewById<ViewGroup>(android.R.id.content)
    return requireNotNull(viewGroup.findRootForTest())
}

private fun View.findRootForTest(): ViewRootForTest? {
    if (this is ViewRootForTest) return this
    if (this is ViewGroup) {
        for (i in 0 until childCount) {
            val composeRoot = getChildAt(i).findRootForTest()
            if (composeRoot != null) {
                return composeRoot
            }
        }
    }
    return null
}
