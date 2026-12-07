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

package androidx.window.testing.area

import android.graphics.Rect
import android.os.Binder
import androidx.window.area.WindowArea
import androidx.window.area.WindowAreaCapability
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_PRESENT_ON_AREA
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_TRANSFER_TO_AREA
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_AVAILABLE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_UNAVAILABLE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_UNSUPPORTED
import androidx.window.area.WindowAreaToken
import androidx.window.testing.layout.TestWindowMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Test class to verify [WindowArea] test creation functions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class WindowAreaTestingTest {

    /** Verifies the default values of [WindowArea]. */
    @Test
    fun testWindowAreaDefaultValues() {
        val windowArea = WindowArea()

        assertEquals(TestWindowMetrics(bounds = Rect()), windowArea.windowMetrics)
        assertEquals(WindowArea.Type.TYPE_REAR_FACING, windowArea.type)
        assertEquals(
            WindowAreaCapability(OPERATION_TRANSFER_TO_AREA, WINDOW_AREA_STATUS_UNSUPPORTED),
            windowArea.getCapability(OPERATION_TRANSFER_TO_AREA),
        )
        assertEquals(
            WindowAreaCapability(OPERATION_PRESENT_ON_AREA, WINDOW_AREA_STATUS_UNSUPPORTED),
            windowArea.getCapability(OPERATION_PRESENT_ON_AREA),
        )
    }

    /** Verifies separate default [WindowArea] calls produce distinct tokens. */
    @Test
    fun testWindowAreaDefaultTokensAreDistinct() {
        val firstArea = WindowArea()
        val secondArea = WindowArea()

        assertNotEquals(firstArea.token, secondArea.token)
        assertNotEquals(firstArea, secondArea)
    }

    /** Verifies [WindowArea] with custom metrics, token, and capabilities. */
    @Test
    fun testWindowAreaCustomValues() {
        val metrics = TestWindowMetrics(bounds = Rect(0, 0, 1080, 1080))
        val binder = Binder()
        val capabilities =
            mapOf(
                OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_AVAILABLE,
                OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_UNAVAILABLE,
            )

        val windowArea =
            WindowArea(
                metrics = metrics,
                type = WindowArea.Type.TYPE_REAR_FACING,
                token = binder,
                capabilities = capabilities,
            )

        assertEquals(metrics, windowArea.windowMetrics)
        assertEquals(WindowArea.Type.TYPE_REAR_FACING, windowArea.type)
        assertEquals(WindowAreaToken.fromBinder(binder), windowArea.token)
        assertEquals(
            WindowAreaCapability(OPERATION_TRANSFER_TO_AREA, WINDOW_AREA_STATUS_AVAILABLE),
            windowArea.getCapability(OPERATION_TRANSFER_TO_AREA),
        )
        assertEquals(
            WindowAreaCapability(OPERATION_PRESENT_ON_AREA, WINDOW_AREA_STATUS_UNAVAILABLE),
            windowArea.getCapability(OPERATION_PRESENT_ON_AREA),
        )
    }
}
