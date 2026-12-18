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

import androidx.annotation.RestrictTo

/**
 * Callback for receiving updates from [XrDeviceManager.addXrDeviceConnectionCallback] when
 * [XrDevice]s connect to or disconnect from the XR device system.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface XrDeviceConnectionCallback {
    /**
     * Called when an [XrDevice] connects and becomes available, and for each currently available
     * [XrDevice] once this callback is added.
     *
     * [device] is fully initialized, and it's the same [XrDevice] that the rest of
     * [XrDeviceManager] reports for the device.
     *
     * Projected devices require SDK >= 37 to be discoverable as an [XrDevice].
     *
     * @param device the connected [XrDevice]
     */
    public fun onAvailableDeviceConnected(device: XrDevice) {}

    /**
     * Called when a previously available [XrDevice] disconnects and is no longer available.
     *
     * [device] isn't reused: if the device connects again, [onAvailableDeviceConnected] is called
     * with a new [XrDevice].
     *
     * @param device the disconnected [XrDevice]
     */
    public fun onAvailableDeviceDisconnected(device: XrDevice) {}
}
