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

package androidx.xr.testutils

import android.app.Activity
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.lang.ref.WeakReference
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * Unit tests for [TestAppActivityLeakTest] focus-drain behavior.
 *
 * Uses a fake [TestAppActivityLeakTest] subclass to simulate Android's `InputMethodManager`
 * retaining the finished [Activity] in `mCurRootView` until another [Activity] launches.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
class TestAppActivityLeakTestTest {

    /** Delays destruction after [finish] across polls to simulate async teardown. */
    private open class FakeActivity(private val destroyAfterChecks: Int = 2) : Activity() {
        private var destroyChecks = 0
        var destroyed = false
            private set

        override fun isDestroyed(): Boolean {
            // Delay destruction after finish() until the Nth poll to simulate async teardown.
            if (isFinishing && !destroyed && ++destroyChecks >= destroyAfterChecks) {
                destroyed = true
            }
            return destroyed
        }
    }

    private class FakeTargetActivity : FakeActivity()

    /** Delays focus and destruction across polls so tests exercise the `waitUntil` loops. */
    private class FakeDrainActivity(
        private val focusAfterChecks: Int = 2,
        destroyAfterChecks: Int = 2,
        private val onWindowFocused: (Activity) -> Unit = {},
    ) : FakeActivity(destroyAfterChecks) {
        private var focusChecks = 0
        var isFocused = false
            private set

        override fun hasWindowFocus(): Boolean {
            // Delay focus until the Nth poll to simulate async window focus.
            if (!isFocused && ++focusChecks >= focusAfterChecks) {
                isFocused = true
                onWindowFocused(this)
            }
            return isFocused
        }
    }

    /** Tracks launches, heap dumps, and simulated GC roots for a single test run. */
    private class HarnessState {
        val launchedClasses = mutableListOf<Class<out Activity>>()
        var dumpHeapCount = 0
        var targetRef: WeakReference<FakeActivity>? = null
        var targetFinishedBeforeDrainLaunch = false
        var targetDestroyedBeforeDrainLaunch = false
        var drainAliveDuringGc = false
        var lastDrainActivity: FakeDrainActivity? = null
        // Simulates InputMethodManager.mCurRootView; replaced when a new Activity gains focus.
        var simulatedImmCurRootView: Activity? = null
        // Simulates an app-owned leak that persists even after launching a drain Activity.
        var realAppLeakHolder: Activity? = null
    }

    /**
     * [TestAppActivityLeakTest] fake that inherits the base class default `focusDrainActivityClass`
     * (`null`) unless a subclass overrides it.
     */
    private abstract class FakeTestAppActivityLeakTest(
        targetClass: Class<out Activity>,
        private val state: HarnessState,
        private val pinTargetInSimulatedImm: Boolean,
        private val pinTargetInRealAppLeak: Boolean,
    ) : TestAppActivityLeakTest(targetClass) {
        override fun startActivity(targetActivityClass: Class<out Activity>): Activity {
            state.launchedClasses.add(targetActivityClass)
            lateinit var created: Activity
            instrumentation.runOnMainSync {
                created =
                    if (targetActivityClass == FakeDrainActivity::class.java) {
                        val target = state.targetRef?.get()
                        state.targetFinishedBeforeDrainLaunch = target?.isFinishing == true
                        state.targetDestroyedBeforeDrainLaunch = target?.destroyed == true
                        FakeDrainActivity(
                                onWindowFocused = { drain -> state.simulatedImmCurRootView = drain }
                            )
                            .also { state.lastDrainActivity = it }
                    } else {
                        FakeTargetActivity().also { target ->
                            state.targetRef = WeakReference(target)
                            if (pinTargetInSimulatedImm) {
                                state.simulatedImmCurRootView = target
                            }
                            if (pinTargetInRealAppLeak) {
                                state.realAppLeakHolder = target
                            }
                        }
                    }
            }
            return created
        }

        override fun assertGarbageCollected(weakRef: WeakReference<*>, maxAttempts: Int) {
            state.lastDrainActivity?.let { drain ->
                state.drainAliveDuringGc = drain.isFocused && !drain.isFinishing && !drain.destroyed
            }
            super.assertGarbageCollected(weakRef, maxAttempts)
        }

        override fun dumpHeap(hprofFile: File) {
            state.dumpHeapCount++
        }
    }

    /**
     * Creates a [TestAppActivityLeakTest] instance backed by fake [Activity] launches.
     *
     * When [drainClass] is `null`, returns [FakeTestAppActivityLeakTest] directly so the base class
     * default `focusDrainActivityClass` is exercised without overriding it. Otherwise, overrides
     * `focusDrainActivityClass` with [drainClass], and [FakeDrainActivity] overwrites
     * [HarnessState.simulatedImmCurRootView] once it gains window focus.
     *
     * @param targetClass target [Activity] class under test
     * @param drainClass drain [Activity] class for
     *   [TestAppActivityLeakTest.focusDrainActivityClass], or `null` to use the base class default
     * @param pinTargetInSimulatedImm whether to retain the target in
     *   [HarnessState.simulatedImmCurRootView]
     * @param pinTargetInRealAppLeak whether to retain the target in
     *   [HarnessState.realAppLeakHolder]
     * @return pair of the configured [TestAppActivityLeakTest] and its [HarnessState]
     */
    private fun createHarness(
        targetClass: Class<out Activity> = FakeTargetActivity::class.java,
        drainClass: Class<out Activity>? = FakeDrainActivity::class.java,
        pinTargetInSimulatedImm: Boolean = false,
        pinTargetInRealAppLeak: Boolean = false,
    ): Pair<TestAppActivityLeakTest, HarnessState> {
        val state = HarnessState()
        val testInstance =
            if (drainClass == null) {
                object :
                    FakeTestAppActivityLeakTest(
                        targetClass,
                        state,
                        pinTargetInSimulatedImm,
                        pinTargetInRealAppLeak,
                    ) {}
            } else {
                object :
                    FakeTestAppActivityLeakTest(
                        targetClass,
                        state,
                        pinTargetInSimulatedImm,
                        pinTargetInRealAppLeak,
                    ) {
                    override val focusDrainActivityClass: Class<out Activity> = drainClass
                }
            }
        return testInstance to state
    }

    /** Verifies the base class default `focusDrainActivityClass` (`null`) passes without a leak. */
    @Test
    fun activity_doesNotLeak_defaultNullDrainClass_passesWhenNotRetained() {
        val (testInstance, state) =
            createHarness(drainClass = null, pinTargetInSimulatedImm = false)

        testInstance.activity_doesNotLeak()

        assertEquals(
            listOf<Class<out Activity>>(FakeTargetActivity::class.java),
            state.launchedClasses,
        )
        assertEquals(0, state.dumpHeapCount)
        assertNull(state.lastDrainActivity)
    }

    /**
     * Control test verifying the base class default `focusDrainActivityClass` (`null`) fails when
     * the target is retained in simulated `InputMethodManager`.
     */
    @Test
    fun activity_doesNotLeak_defaultNullDrainClass_failsWhenRetainedInSimulatedImm() {
        val (testInstance, state) = createHarness(drainClass = null, pinTargetInSimulatedImm = true)

        val error = assertFailsWith<AssertionError> { testInstance.activity_doesNotLeak() }

        assertTrue(error.message.orEmpty().contains("FakeTargetActivity was not garbage collected"))
        assertEquals(
            listOf<Class<out Activity>>(FakeTargetActivity::class.java),
            state.launchedClasses,
        )
        assertEquals(1, state.dumpHeapCount)
        assertNull(state.lastDrainActivity)
    }

    /** Verifies the drain [Activity] clears simulated `InputMethodManager` retention. */
    @Test
    fun activity_doesNotLeak_launchesDrainActivityAndClearsSimulatedImmRetention() {
        val (testInstance, state) = createHarness(pinTargetInSimulatedImm = true)

        testInstance.activity_doesNotLeak()

        assertEquals(
            listOf<Class<out Activity>>(
                FakeTargetActivity::class.java,
                FakeDrainActivity::class.java,
            ),
            state.launchedClasses,
        )
        assertEquals(0, state.dumpHeapCount)
        assertTrue(state.targetFinishedBeforeDrainLaunch)
        assertTrue(state.targetDestroyedBeforeDrainLaunch)
        assertTrue(state.drainAliveDuringGc)
        val drain = assertNotNull(state.lastDrainActivity)
        assertTrue(drain.isFocused)
        assertTrue(drain.isFinishing)
        assertTrue(drain.destroyed)
    }

    /** Verifies a real leak fails, dumps the heap, and finishes the drain [Activity]. */
    @Test
    fun activity_doesNotLeak_failsAndFinishesDrainActivityOnRealLeak() {
        val (testInstance, state) =
            createHarness(pinTargetInSimulatedImm = true, pinTargetInRealAppLeak = true)

        val error = assertFailsWith<AssertionError> { testInstance.activity_doesNotLeak() }

        assertTrue(error.message.orEmpty().contains("FakeTargetActivity was not garbage collected"))
        assertEquals(1, state.dumpHeapCount)
        assertTrue(state.targetFinishedBeforeDrainLaunch)
        assertTrue(state.targetDestroyedBeforeDrainLaunch)
        assertTrue(state.drainAliveDuringGc)
        val drain = assertNotNull(state.lastDrainActivity)
        assertTrue(drain.isFocused)
        assertTrue(drain.isFinishing)
        assertTrue(drain.destroyed)
    }

    /** Verifies the test skips launching the drain [Activity] when it matches the target. */
    @Test
    fun activity_doesNotLeak_doesNotLaunchSelfWhenDrainClassMatchesTarget() {
        val (testInstance, state) =
            createHarness(
                targetClass = FakeTargetActivity::class.java,
                drainClass = FakeTargetActivity::class.java,
                pinTargetInSimulatedImm = false,
            )

        testInstance.activity_doesNotLeak()

        assertEquals(
            listOf<Class<out Activity>>(FakeTargetActivity::class.java),
            state.launchedClasses,
        )
        assertEquals(0, state.dumpHeapCount)
        assertNull(state.lastDrainActivity)
    }
}
