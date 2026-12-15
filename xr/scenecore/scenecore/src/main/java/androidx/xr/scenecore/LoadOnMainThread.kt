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
import androidx.core.os.HandlerCompat
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Runs [load] on the main thread and returns its result on the caller's dispatcher.
 *
 * The rendering runtime has to start resource loads on the main thread, so the resource factories
 * use this to support callers on any thread. On the main thread, [load] runs directly, so those
 * callers see no change. Off the main thread, it posts to the main [Looper] rather than using
 * `Dispatchers.Main`, which tests often replace with a dispatcher that only runs when the test
 * advances it.
 */
internal suspend fun <T> loadOnMainThread(load: suspend () -> T): T {
    val mainLooper = Looper.getMainLooper()
    if (mainLooper.isCurrentThread) {
        return load()
    }
    val mainHandler = HandlerCompat.createAsync(mainLooper)
    val mainThreadExecutor = Executor { task ->
        if (!mainHandler.post(task)) {
            throw RejectedExecutionException("The main Looper is quitting.")
        }
    }
    // TODO: b/597321920 - Close the loaded asset if the caller is cancelled after load() returns,
    //  since withContext then drops it.
    return withContext(mainThreadExecutor.asCoroutineDispatcher()) { load() }
}
