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

package androidx.xr.scenecore

import android.os.Looper
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf

/**
 * Calls [block] on a background thread, runs the work it posts to the main [Looper], and returns
 * the result of [block].
 *
 * Fails if [block] doesn't switch to the main thread exactly once: if it returns without posting
 * work to the main thread, or if it hasn't returned after the main [Looper] runs that work.
 * [beforeMainThreadRuns] runs after [block] posts its work to the main thread and before the main
 * [Looper] runs it.
 */
internal fun <T> callFromBackgroundThread(
    beforeMainThreadRuns: () -> Unit = {},
    block: suspend () -> T,
): T {
    val mainLooper = shadowOf(Looper.getMainLooper())
    mainLooper.idle()
    val backgroundExecutor = Executors.newSingleThreadExecutor()
    try {
        val result = CoroutineScope(backgroundExecutor.asCoroutineDispatcher()).async { block() }
        // This runs after block suspends, so block has posted its work to the main thread by then.
        backgroundExecutor.submit {}.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertWithMessage("Expected the call to switch to the main thread")
            .that(result.isCompleted)
            .isFalse()
        beforeMainThreadRuns()
        mainLooper.idle()
        // This runs after block resumes on the background thread.
        backgroundExecutor.submit {}.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertWithMessage("Expected the call to return after switching to the main thread once")
            .that(result.isCompleted)
            .isTrue()
        return runBlocking { result.await() }
    } finally {
        backgroundExecutor.shutdown()
    }
}

private const val TIMEOUT_SECONDS = 10L
