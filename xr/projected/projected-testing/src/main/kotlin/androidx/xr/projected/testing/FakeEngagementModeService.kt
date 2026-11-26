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

package androidx.xr.projected.testing

import androidx.xr.projected.platform.IEngagementModeCallback
import androidx.xr.projected.platform.IEngagementModeService
import java.util.concurrent.CopyOnWriteArrayList

/** Fake [IEngagementModeService.Stub] implementation for [ProjectedTestRule]. */
internal class FakeEngagementModeService : IEngagementModeService.Stub() {
    private val callbacks = CopyOnWriteArrayList<IEngagementModeCallback>()
    @Volatile private var lastEngagementModeFlags: Int? = null

    override fun registerCallback(callback: IEngagementModeCallback?) {
        if (callback != null) {
            callbacks.add(callback)
            lastEngagementModeFlags?.let { callback.onEngagementModeChanged(it) }
        }
    }

    override fun unregisterCallback(callback: IEngagementModeCallback?) {
        if (callback != null) {
            callbacks.remove(callback)
        }
    }

    override fun getInterfaceVersion(): Int = VERSION

    fun notifyEngagementModeChanged(flags: Int) {
        lastEngagementModeFlags = flags
        callbacks.forEach { it.onEngagementModeChanged(flags) }
    }
}
