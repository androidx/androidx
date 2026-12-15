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
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Debug
import androidx.annotation.VisibleForTesting
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.getValue
import kotlin.test.assertNotNull
import kotlin.test.fail
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

abstract class TestAppTest(val activityClass: Class<out Activity>) {
    /**
     * Catches uncaught exceptions on any thread (main or background) during a test and rethrows
     * them on the test thread, failing the test case cleanly instead of crashing the
     * AndroidJUnitRunner.
     */
    class CatchUncaughtExceptionsRule : TestRule {
        val caughtExceptions = ConcurrentLinkedQueue<Throwable>()

        override fun apply(base: Statement, description: Description): Statement {
            return object : Statement() {
                override fun evaluate() {
                    val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
                    Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
                        caughtExceptions.add(throwable)
                    }
                    try {
                        base.evaluate()
                        if (caughtExceptions.isNotEmpty()) {
                            throw AssertionError(
                                "Background thread threw uncaught exception during test",
                                caughtExceptions.first(),
                            )
                        }
                    } finally {
                        Thread.setDefaultUncaughtExceptionHandler(originalHandler)
                    }
                }
            }
        }
    }

    protected val instrumentation: Instrumentation by lazy {
        InstrumentationRegistry.getInstrumentation()
    }
    protected val uiAutomation: UiAutomation by lazy { instrumentation.uiAutomation }

    protected fun startActivity(): Activity = startActivity(activityClass)

    @VisibleForTesting
    internal open fun startActivity(targetActivityClass: Class<out Activity>): Activity {
        val monitor = instrumentation.addMonitor(targetActivityClass.name, null, false)
        val packageName = instrumentation.targetContext.packageName
        val componentName = ComponentName(packageName, targetActivityClass.name)
        val command = "am start -f 0x10008000 -n ${componentName.flattenToString()}"
        uiAutomation.executeShellCommand(command).checkError()
        val activity =
            assertNotNull(
                monitor.waitForActivityWithTimeout(20000),
                "Failed to launch Activity ${targetActivityClass.name} within 20 seconds timeout.",
            )

        instrumentation.removeMonitor(monitor)

        // Wait for the main thread to be idle
        instrumentation.waitForIdleSync()

        return activity
    }

    protected fun takeScreenshotWithTimeout(timeoutMillis: Long = 8000L): Bitmap {
        val startTime = System.currentTimeMillis()
        var screenshot = uiAutomation.takeScreenshot()
        while (screenshot == null && (System.currentTimeMillis() - startTime) < timeoutMillis) {
            CountDownLatch(1).await(200, TimeUnit.MILLISECONDS)
            instrumentation.waitForIdleSync()
            screenshot = uiAutomation.takeScreenshot()
        }
        return assertNotNull(
            screenshot,
            "Failed to take screenshot for Activity ${activityClass.name} within ${timeoutMillis}ms.",
        )
    }

    protected fun assertScreenshotChanged(screenshotBefore: Bitmap, timeoutMillis: Long = 8000L) {
        val startTime = System.currentTimeMillis()
        var screenshotAfter = takeScreenshotWithTimeout(timeoutMillis)
        while (
            screenshotBefore.sameAs(screenshotAfter) &&
                (System.currentTimeMillis() - startTime) < timeoutMillis
        ) {
            // waitForIdleSync may return too quickly on its own, using a CountDownLatch to give the
            // compositor some time to update the UI. This only happens in cases where the UI
            // has not immediately rendered, so we wait some time for the screen to update
            CountDownLatch(1).await(200, TimeUnit.MILLISECONDS)
            instrumentation.waitForIdleSync()
            screenshotAfter = takeScreenshotWithTimeout(timeoutMillis)
        }
        if (screenshotBefore.sameAs(screenshotAfter)) {
            fail(
                "The screenshot did not change after launching Activity ${activityClass.name}. " +
                    "The screen UI might not have rendered correctly."
            )
        }
    }

    @VisibleForTesting
    internal open fun assertGarbageCollected(weakRef: WeakReference<*>, maxAttempts: Int = 50) {
        var attempts = 0
        while ((weakRef.get() != null) && (attempts < maxAttempts)) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            CountDownLatch(1).await(100, TimeUnit.MILLISECONDS)
            attempts++
        }

        if (attempts == maxAttempts) {
            val fileName = "leak_${activityClass.simpleName}.hprof"
            val hprofFile = File(instrumentation.targetContext.filesDir, fileName)
            try {
                dumpHeap(hprofFile)
            } catch (e: Exception) {
                fail(
                    "Activity ${activityClass.simpleName} was not garbage collected " +
                        "(failed to dump heap: ${e.message})"
                )
            }
            val pullCommand = "adb pull ${hprofFile.absolutePath} ."
            fail(
                """
                Activity ${activityClass.simpleName} was not garbage collected
                after $attempts attempts.
                Heap dump saved to: ${hprofFile.absolutePath}
                To analyze with ahat:
                  1. Pull the heap dump:
                     $pullCommand
                  2. Launch ahat:
                     ahat $fileName
                  3. Open http://localhost:7100 and search for
                     '${activityClass.simpleName}' to view the shortest path to GC root.
                Or drag and drop '$fileName' into Android Studio to inspect with the Profiler.
                """
                    .trimIndent()
            )
        }
    }

    @VisibleForTesting
    internal open fun dumpHeap(hprofFile: File) {
        Debug.dumpHprofData(hprofFile.absolutePath)
    }
}
