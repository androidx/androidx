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

package androidx.xr.scenecore.testing.internal

import androidx.xr.scenecore.runtime.RotatableComponent
import androidx.xr.scenecore.runtime.RotateEvent
import androidx.xr.scenecore.runtime.RotateEventListener
import java.util.concurrent.Executor

/** Test-only implementation of [androidx.xr.scenecore.runtime.RotatableComponent] */
internal class FakeRotatableComponent : FakeComponent(), RotatableComponent {
    /** The number of times [reset] has been called. */
    internal var resetCount: Int = 0
        private set

    internal val rotateEventListenersMap: MutableMap<RotateEventListener, Executor> = mutableMapOf()

    @Suppress("ExecutorRegistration")
    override fun addRotateEventListener(
        executor: Executor,
        rotateEventListener: RotateEventListener,
    ) {
        rotateEventListenersMap[rotateEventListener] = executor
    }

    override fun removeRotateEventListener(rotateEventListener: RotateEventListener) {
        rotateEventListenersMap.remove(rotateEventListener)
    }

    internal fun onRotateEvent(event: RotateEvent) {
        for ((listener, executor) in rotateEventListenersMap.toMap()) {
            executor.execute { listener.onRotateEvent(event) }
        }
    }

    override fun reset() {
        resetCount++
    }
}
