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

import android.companion.virtual.VirtualDeviceManager
import android.content.Context
import android.hardware.display.VirtualDisplayConfig
import android.os.Build
import androidx.annotation.RequiresApi
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowVirtualDeviceManager
import org.robolectric.shadows.ShadowVirtualDeviceManager.ShadowVirtualDevice
import org.robolectric.shadows.VirtualDeviceParamsBuilder

/**
 * A virtual device that is created with Robolectric's [ShadowVirtualDeviceManager].
 *
 * @param name the name of the virtual device, which must be unique
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class TestVirtualDevice(context: Context, name: String) {
    private val shadowVirtualDevice: ShadowVirtualDevice

    /** The ID that the system assigned to this virtual device. */
    val deviceId: Int

    init {
        val virtualDeviceManager = context.getSystemService(VirtualDeviceManager::class.java)
        val virtualDevice =
            Shadow.extract<ShadowVirtualDeviceManager>(virtualDeviceManager)
                .createVirtualDevice(
                    /* associationId= */ 1,
                    VirtualDeviceParamsBuilder.newBuilder().setName(name).build(),
                )
        shadowVirtualDevice = Shadow.extract(virtualDevice)
        deviceId = virtualDeviceManager.virtualDevices.single { it.name == name }.deviceId
    }

    /** Adds a virtual display named [displayName] to this device and returns its display ID. */
    fun addDisplay(displayName: String): Int =
        shadowVirtualDevice
            .createVirtualDisplay(
                VirtualDisplayConfig.Builder(
                        displayName,
                        /* width= */ 640,
                        /* height= */ 480,
                        /* densityDpi= */ 160,
                    )
                    .build(),
                /* executor= */ null,
                /* callback= */ null,
            )
            .display
            .displayId

    /** Closes this virtual device, which removes it from [VirtualDeviceManager]. */
    fun close() {
        shadowVirtualDevice.close()
    }
}
