/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.test.backup.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AppResetModeTest {

    @Test
    fun testResetModesToStringAndEquality() {
        assertEquals("CLEAR_DATA", AppResetMode.CLEAR_DATA.toString())
        assertEquals("REINSTALL", AppResetMode.REINSTALL.toString())
        assertEquals(AppResetMode.CLEAR_DATA, AppResetMode.CLEAR_DATA)
        assertEquals(AppResetMode.CLEAR_DATA.hashCode(), AppResetMode.CLEAR_DATA.hashCode())
        assertNotEquals(AppResetMode.CLEAR_DATA, AppResetMode.REINSTALL)
    }
}
