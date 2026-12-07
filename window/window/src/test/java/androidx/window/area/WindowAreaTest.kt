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

package androidx.window.area

import android.graphics.Rect
import android.os.Binder
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_PRESENT_ON_AREA
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_TRANSFER_TO_AREA
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_AVAILABLE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_UNAVAILABLE
import androidx.window.layout.WindowMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests for [WindowArea]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class WindowAreaTest {

    @Test
    fun testCapabilityMap_isDefensiveCopyOfSourceMap() {
        val sourceMap =
            mutableMapOf(
                OPERATION_TRANSFER_TO_AREA to
                    WindowAreaCapability(OPERATION_TRANSFER_TO_AREA, WINDOW_AREA_STATUS_AVAILABLE)
            )
        val windowArea = createWindowArea(sourceMap)

        sourceMap[OPERATION_TRANSFER_TO_AREA] =
            WindowAreaCapability(OPERATION_TRANSFER_TO_AREA, WINDOW_AREA_STATUS_UNAVAILABLE)
        sourceMap[OPERATION_PRESENT_ON_AREA] =
            WindowAreaCapability(OPERATION_PRESENT_ON_AREA, WINDOW_AREA_STATUS_AVAILABLE)

        assertEquals(setOf(OPERATION_TRANSFER_TO_AREA), windowArea.capabilityMap.keys)
        assertEquals(
            WINDOW_AREA_STATUS_AVAILABLE,
            windowArea.getCapability(OPERATION_TRANSFER_TO_AREA).status,
        )
    }

    @Test
    fun testCapabilityMap_isUnmodifiable() {
        val windowArea =
            createWindowArea(
                mapOf(
                    OPERATION_TRANSFER_TO_AREA to
                        WindowAreaCapability(
                            OPERATION_TRANSFER_TO_AREA,
                            WINDOW_AREA_STATUS_AVAILABLE,
                        )
                )
            )

        @Suppress("UNCHECKED_CAST")
        val mutableView =
            windowArea.capabilityMap
                as MutableMap<WindowAreaCapability.Operation, WindowAreaCapability>
        assertThrows(UnsupportedOperationException::class.java) {
            mutableView[OPERATION_PRESENT_ON_AREA] =
                WindowAreaCapability(OPERATION_PRESENT_ON_AREA, WINDOW_AREA_STATUS_AVAILABLE)
        }
    }

    private fun createWindowArea(
        capabilityMap: Map<WindowAreaCapability.Operation, WindowAreaCapability>
    ): WindowArea =
        WindowArea(
            windowMetrics = WindowMetrics(Rect(), density = 1f),
            type = WindowArea.Type.TYPE_REAR_FACING,
            token = WindowAreaToken.fromBinder(Binder()),
            capabilityMap = capabilityMap,
        )
}
