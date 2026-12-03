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

package androidx.compose.testutils

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.core.util.Consumer
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue

/**
 * Runs [actionOnUiThread] on the UI thread and blocks until
 * [ComponentActivity.onConfigurationChanged] receives a [Configuration] satisfying [predicate] and
 * finishes dispatching to the view hierarchy.
 */
fun ComponentActivity.waitForConfigurationChange(
    predicate: (Configuration) -> Boolean = { true },
    actionOnUiThread: Runnable,
) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val latch = CountDownLatch(1)
    val listener =
        Consumer<Configuration> { newConfig ->
            if (predicate(newConfig)) {
                latch.countDown()
            }
        }

    try {
        instrumentation.runOnMainSync {
            addOnConfigurationChangedListener(listener)
            actionOnUiThread.run()
        }

        assertTrue(
            "Timed out waiting for configuration change on $this",
            latch.await(15, TimeUnit.SECONDS),
        )
        // Wait for another main-thread turn so DecorView.dispatchConfigurationChanged
        // (which runs after Activity.onConfigurationChanged) has completed.
        instrumentation.runOnMainSync {}
    } finally {
        removeOnConfigurationChangedListener(listener)
    }
}
