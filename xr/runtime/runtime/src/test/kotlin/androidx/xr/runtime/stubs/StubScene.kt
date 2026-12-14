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

package androidx.xr.runtime

import androidx.xr.runtime.internal.JxrRuntime

/**
 * Stub implementation of SceneCore's `Scene` [SessionConnector] for testing purposes.
 *
 * Like `Scene`, [Session.create] only attaches it to sessions that have a scene runtime.
 */
internal class StubScene : SessionConnector {

    internal var isInitialized: Boolean = false
    internal var isClosed: Boolean = false
    internal var initializedRuntimes: List<JxrRuntime> = emptyList()

    override fun initialize(runtimes: List<JxrRuntime>) {
        isInitialized = true
        initializedRuntimes = runtimes
    }

    override fun close() {
        isClosed = true
    }
}
