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
import java.lang.ref.WeakReference
import org.junit.Test

/**
 * Abstract parameterized base test class for testing XR Activities for memory leaks after
 * finishing. Other libraries can subclass this to automatically inherit these activity leak tests.
 */
abstract class TestAppActivityLeakTest(activityClass: Class<out Activity>) :
    TestAppTest(activityClass) {

    /**
     * Returns whether the activity under test requires spatial rendering / split engine resources.
     * Subclasses can override this to customize test execution behavior. Defaults to false.
     */
    protected open val requiresSplitEngine: Boolean = false

    /**
     * Optional lightweight [Activity] in the target app package launched after finishing
     * [activityClass] so `InputMethodManager.mCurRootView` switches to the new window and releases
     * the finished Activity.
     */
    protected open val focusDrainActivityClass: Class<out Activity>? = null

    @Test
    @XrDeviceTest
    fun activity_doesNotLeak() {
        val weakActivityRef = WeakReference(startActivity())

        // Finish the Activity and wait for destruction so its windows cannot steal focus back
        instrumentation.runOnMainSync { weakActivityRef.get()?.finish() }
        weakActivityRef.waitUntilDestroyed()

        // Launch a drain Activity, if set, so InputMethodManager releases the finished one.
        val drainActivity =
            focusDrainActivityClass?.takeIf { it != activityClass }?.let { startActivity(it) }
        try {
            // Keep drainActivity focused during GC so InputMethodManager switches mCurRootView
            drainActivity?.waitForWindowFocus()
            assertGarbageCollected(weakActivityRef)
        } finally {
            // Close drainActivity even if the leak check fails
            drainActivity?.finishAndWaitUntilDestroyed()
        }

        if (requiresSplitEngine) {
            // TODO(b/552839023): Platform issue during rapid spatial renderer teardown and
            // re-initialization.
            sleep(200)
        }
    }

    private fun Activity.waitForWindowFocus() {
        waitUntil(description = "${this::class.java.simpleName} to gain window focus") {
            var hasFocus = false
            instrumentation.runOnMainSync { hasFocus = hasWindowFocus() }
            hasFocus
        }
    }

    private fun WeakReference<Activity>.waitUntilDestroyed() {
        waitUntilDestroyed(activityClass.simpleName) { get()?.isDestroyed ?: true }
    }

    private fun Activity.finishAndWaitUntilDestroyed() {
        instrumentation.runOnMainSync { finish() }
        waitUntilDestroyed(this::class.java.simpleName) { isDestroyed }
    }

    private fun waitUntilDestroyed(name: String, isDestroyed: () -> Boolean) {
        waitUntil(description = "$name to be destroyed") {
            var destroyed = false
            instrumentation.runOnMainSync { destroyed = isDestroyed() }
            destroyed
        }
    }
}
