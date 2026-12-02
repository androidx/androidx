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

package androidx.ink.brush.color

import androidx.collection.intObjectMapOf
import androidx.ink.brush.color.colorspace.ColorSpace
import androidx.ink.brush.color.colorspace.ColorSpaces
import androidx.ink.brush.color.colorspace.CopyOnWriteIntObjectMap
import androidx.ink.brush.color.colorspace.RenderIntent
import androidx.ink.brush.color.colorspace.Rgb
import androidx.ink.brush.color.colorspace.connect
import androidx.ink.nativeloader.InkInternalOnlyApi
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.fail

@OptIn(InkInternalOnlyApi::class)
class ColorSpaceConnectorCacheTest {

    @Test
    fun copyOnWriteIntObjectMap_returnsPrePopulatedEntriesWithoutInvokingDefaultValue() {
        val first = Any()
        val second = Any()
        val third = Any()
        val map = CopyOnWriteIntObjectMap(intObjectMapOf(1, first, 2, second, 3, third))

        assertSame(first, map.getOrPut(1) { fail("defaultValue should not run for existing key") })
        assertSame(second, map.getOrPut(2) { fail("defaultValue should not run for existing key") })
        assertSame(third, map.getOrPut(3) { fail("defaultValue should not run for existing key") })
    }

    @Test
    fun copyOnWriteIntObjectMap_cachesNewEntriesAndPreservesExisting() {
        val first = Any()
        val second = Any()
        val third = Any()
        val map = CopyOnWriteIntObjectMap(intObjectMapOf(1, first, 2, second, 3, third))

        var invocations = 0
        val inserted =
            map.getOrPut(42) {
                invocations++
                Any()
            }
        assertEquals(1, invocations)
        assertSame(
            inserted,
            map.getOrPut(42) { fail("defaultValue should not run for cached key") },
        )

        val insertedZero = map.getOrPut(0) { Any() }
        val insertedNegative = map.getOrPut(-1) { Any() }
        assertSame(insertedZero, map.getOrPut(0) { fail("defaultValue should not run for key 0") })
        assertSame(
            insertedNegative,
            map.getOrPut(-1) { fail("defaultValue should not run for negative key") },
        )

        // Pre-populated and earlier inserted entries remain intact after subsequent copy-on-write
        // updates.
        assertSame(first, map.getOrPut(1) { fail("defaultValue should not run for existing key") })
        assertSame(second, map.getOrPut(2) { fail("defaultValue should not run for existing key") })
        assertSame(third, map.getOrPut(3) { fail("defaultValue should not run for existing key") })
        assertSame(
            inserted,
            map.getOrPut(42) { fail("defaultValue should not run for cached key") },
        )
    }

    @Test
    fun copyOnWriteIntObjectMap_defaultValueExceptionLeavesMapUnchanged() {
        val existing = Any()
        val map = CopyOnWriteIntObjectMap(intObjectMapOf(1, existing, 2, Any(), 3, Any()))

        assertFailsWith<IllegalStateException> {
            map.getOrPut(99) { throw IllegalStateException("boom") }
        }

        val recovered = Any()
        assertSame(recovered, map.getOrPut(99) { recovered })
        assertSame(
            existing,
            map.getOrPut(1) { fail("defaultValue should not run for existing key") },
        )
    }

    @Test
    fun connect_builtInNonPrePopulatedConnectorsAreCached() {
        val prePopulatedSrgb = ColorSpaces.Srgb.connect()
        val prePopulatedSrgbToOklab = ColorSpaces.Srgb.connect(ColorSpaces.Oklab)
        val prePopulatedOklabToSrgb = ColorSpaces.Oklab.connect()

        val displayP3ToSrgb1 = ColorSpaces.DisplayP3.connect(ColorSpaces.Srgb)
        val displayP3ToSrgb2 = ColorSpaces.DisplayP3.connect(ColorSpaces.Srgb)
        assertSame(displayP3ToSrgb1, displayP3ToSrgb2)

        val srgbToDisplayP31 = ColorSpaces.Srgb.connect(ColorSpaces.DisplayP3)
        val srgbToDisplayP32 = ColorSpaces.Srgb.connect(ColorSpaces.DisplayP3)
        assertSame(srgbToDisplayP31, srgbToDisplayP32)

        val linearExtendedToDisplayP31 =
            ColorSpaces.LinearExtendedSrgb.connect(ColorSpaces.DisplayP3)
        val linearExtendedToDisplayP32 =
            ColorSpaces.LinearExtendedSrgb.connect(ColorSpaces.DisplayP3)
        assertSame(linearExtendedToDisplayP31, linearExtendedToDisplayP32)

        val relative1 = ColorSpaces.DciP3.connect(ColorSpaces.Srgb, RenderIntent.Relative)
        val relative2 = ColorSpaces.DciP3.connect(ColorSpaces.Srgb, RenderIntent.Relative)
        assertSame(relative1, relative2)
        assertEquals(RenderIntent.Relative, relative1.renderIntent)

        val absolute1 = ColorSpaces.DciP3.connect(ColorSpaces.Srgb, RenderIntent.Absolute)
        val absolute2 = ColorSpaces.DciP3.connect(ColorSpaces.Srgb, RenderIntent.Absolute)
        assertSame(absolute1, absolute2)
        assertEquals(RenderIntent.Absolute, absolute1.renderIntent)
        assertNotSame(relative1, absolute1)

        val saturation1 = ColorSpaces.DciP3.connect(ColorSpaces.Srgb, RenderIntent.Saturation)
        val saturation2 = ColorSpaces.DciP3.connect(ColorSpaces.Srgb, RenderIntent.Saturation)
        assertSame(saturation1, saturation2)
        assertEquals(RenderIntent.Saturation, saturation1.renderIntent)
        assertNotSame(relative1, saturation1)

        // Pre-populated connectors must remain cached across copy-on-write updates.
        assertSame(prePopulatedSrgb, ColorSpaces.Srgb.connect())
        assertSame(prePopulatedSrgbToOklab, ColorSpaces.Srgb.connect(ColorSpaces.Oklab))
        assertSame(prePopulatedOklabToSrgb, ColorSpaces.Oklab.connect())
    }

    @Test
    fun connect_customColorSpaceConnectorIsNotCached() {
        val customRgb = Rgb("Custom sRGB", SRGB_TO_XYZ, { it }, { it })
        assertEquals(ColorSpace.MIN_ID, customRgb.id)

        val fromCustom1 = customRgb.connect(ColorSpaces.Srgb)
        val fromCustom2 = customRgb.connect(ColorSpaces.Srgb)
        assertNotSame(fromCustom1, fromCustom2)
        assertSame(customRgb, fromCustom1.source)
        assertSame(ColorSpaces.Srgb, fromCustom1.destination)
        assertArrayEquals(
            fromCustom1.transform(0.5f, 0.25f, 0.75f),
            fromCustom2.transform(0.5f, 0.25f, 0.75f),
            1e-6f,
        )

        val toCustom1 = ColorSpaces.Srgb.connect(customRgb)
        val toCustom2 = ColorSpaces.Srgb.connect(customRgb)
        assertNotSame(toCustom1, toCustom2)
        assertSame(ColorSpaces.Srgb, toCustom1.source)
        assertSame(customRgb, toCustom1.destination)
        assertArrayEquals(
            toCustom1.transform(0.5f, 0.25f, 0.75f),
            toCustom2.transform(0.5f, 0.25f, 0.75f),
            1e-6f,
        )
    }

    companion object {
        private val SRGB_TO_XYZ =
            floatArrayOf(
                0.412391f,
                0.212639f,
                0.019331f,
                0.357584f,
                0.715169f,
                0.119195f,
                0.180481f,
                0.072192f,
                0.950532f,
            )

        private fun assertArrayEquals(a: FloatArray, b: FloatArray, eps: Float) {
            for (i in a.indices) {
                if (a[i].compareTo(b[i]) != 0 && abs(a[i] - b[i]) > eps) {
                    fail("Expected " + a[i] + ", received " + b[i])
                }
            }
        }
    }
}
