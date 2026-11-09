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

import android.os.Binder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests for [WindowAreaToken] equality semantics. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class WindowAreaTokenTest {

    @Test
    fun testSameBinder_tokensAreEqualWithEqualHashCodes() {
        val binder = Binder()

        val first = WindowAreaToken.fromBinder(binder)
        val second = WindowAreaToken.fromBinder(binder)

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
    }

    @Test
    fun testDifferentBindersWithNullDescriptor_tokensAreNotEqual() {
        val first = WindowAreaToken.fromBinder(Binder())
        val second = WindowAreaToken.fromBinder(Binder())

        assertNotEquals(first, second)
    }

    @Test
    fun testDifferentBindersWithSameDescriptor_tokensAreNotEqual() {
        val descriptor = "androidx.window.area.TestDescriptor"
        val firstBinder = Binder().apply { attachInterface(null, descriptor) }
        val secondBinder = Binder().apply { attachInterface(null, descriptor) }

        val first = WindowAreaToken.fromBinder(firstBinder)
        val second = WindowAreaToken.fromBinder(secondBinder)

        assertEquals(firstBinder.interfaceDescriptor, secondBinder.interfaceDescriptor)
        assertNotEquals(first, second)
    }
}
