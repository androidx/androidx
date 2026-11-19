/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.camera.camera2.pipe.core

import android.os.Handler
import java.util.concurrent.Executor

/**
 * An adapter [Executor] that posts all executed tasks onto the given [Handler].
 *
 * Tasks submitted after the [Handler]'s [android.os.Looper] has started quitting are logged and
 * dropped instead of throwing [java.util.concurrent.RejectedExecutionException], because platform
 * callers such as Camera2 extension sessions dispatch callbacks from framework threads that do not
 * catch [java.util.concurrent.RejectedExecutionException] during teardown.
 */
internal class HandlerExecutor(private val handler: Handler) : Executor {

    override fun execute(command: Runnable) {
        if (!handler.post(command)) {
            Log.warn { "$handler is shutting down, dropping $command" }
        }
    }
}
