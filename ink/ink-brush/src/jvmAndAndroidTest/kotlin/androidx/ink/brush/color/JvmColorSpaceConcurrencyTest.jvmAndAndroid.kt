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

package androidx.ink.brush.color

import androidx.ink.brush.color.colorspace.ColorSpaces
import androidx.ink.brush.color.colorspace.Connector
import androidx.ink.brush.color.colorspace.RenderIntent
import androidx.ink.brush.color.colorspace.connect
import androidx.ink.nativeloader.InkInternalOnlyApi
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

@OptIn(InkInternalOnlyApi::class)
class JvmColorSpaceConcurrencyTest {

    @Test
    fun connect_sameKeyConcurrentRace_returnsIdenticalConnector() {
        // Uses RenderIntent.Absolute exclusively so every pair is guaranteed cold regardless of
        // JUnit
        // test execution order.
        val pairs =
            listOf(
                ColorSpaces.Bt2020 to ColorSpaces.DisplayP3,
                ColorSpaces.DisplayP3 to ColorSpaces.Srgb,
                ColorSpaces.LinearExtendedSrgb to ColorSpaces.DisplayP3,
                ColorSpaces.ProPhotoRgb to ColorSpaces.AdobeRgb,
                ColorSpaces.CieLab to ColorSpaces.Acescg,
                ColorSpaces.CieXyz to ColorSpaces.DciP3,
                ColorSpaces.Oklab to ColorSpaces.Bt2020Pq,
                ColorSpaces.DisplayP3 to ColorSpaces.DisplayP3,
            )
        val executor = Executors.newFixedThreadPool(THREAD_COUNT)
        try {
            for ((source, destination) in pairs) {
                val barrier = CyclicBarrier(THREAD_COUNT)
                val futures =
                    List(THREAD_COUNT) {
                        executor.submit(
                            Callable {
                                barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                val connector = source.connect(destination, RenderIntent.Absolute)
                                val transformed = connector.transform(0.5f, 0.4f, 0.3f)
                                connector to transformed
                            }
                        )
                    }

                val results = futures.map { it.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
                val expectedConnector = results.first().first
                val expectedTransformed = results.first().second
                val expectedIntent =
                    if (source === destination) RenderIntent.Relative else RenderIntent.Absolute

                assertSame(source, expectedConnector.source)
                assertSame(destination, expectedConnector.destination)
                assertEquals(expectedIntent, expectedConnector.renderIntent)
                assertEquals(3, expectedTransformed.size)

                for ((connector, transformed) in results) {
                    assertSame(expectedConnector, connector)
                    assertEquals(3, transformed.size)
                    for (i in 0..2) {
                        assertEquals(expectedTransformed[i].toBits(), transformed[i].toBits())
                    }
                }
                assertSame(expectedConnector, source.connect(destination, RenderIntent.Absolute))
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun connectAndConvert_concurrentBuiltInPairs_isThreadSafeAndConsistent() {
        val colorSpaces = ColorSpaces.ColorSpacesArray
        // Exclude RenderIntent.Absolute so connect_sameKeyConcurrentRace_returnsIdenticalConnector
        // always starts with cold keys regardless of JUnit execution order.
        val intents =
            listOf(RenderIntent.Perceptual, RenderIntent.Relative, RenderIntent.Saturation)
        val numColorSpaces = colorSpaces.size
        val totalPairs = numColorSpaces * numColorSpaces
        val totalKeys = totalPairs * intents.size

        val executor = Executors.newFixedThreadPool(THREAD_COUNT)
        val startBarrier = CyclicBarrier(THREAD_COUNT)
        try {
            val futures =
                List(THREAD_COUNT) { threadIndex ->
                    executor.submit(
                        Callable {
                            val connectors = arrayOfNulls<Connector>(totalKeys)
                            val convertedColors = LongArray(totalPairs)
                            // Use distinct offsets and strides coprime to totalKeys so each worker
                            // thread visits
                            // every built-in combination in a different order, maximizing
                            // concurrent cache
                            // insertions and lookups.
                            val stride = coprimeStride(totalKeys, threadIndex)
                            val startOffset = (threadIndex * 97) % totalKeys

                            startBarrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)

                            for (step in 0 until totalKeys) {
                                val keyIndex = (startOffset + step * stride) % totalKeys
                                val intentIndex = keyIndex / totalPairs
                                val pairIndex = keyIndex % totalPairs
                                val src = colorSpaces[pairIndex / numColorSpaces]
                                val dst = colorSpaces[pairIndex % numColorSpaces]
                                val intent = intents[intentIndex]

                                val connector = src.connect(dst, intent)
                                assertNotNull(connector)
                                assertSame(src, connector.source)
                                assertSame(dst, connector.destination)
                                val expectedIntent =
                                    if (src === dst) RenderIntent.Relative else intent
                                assertEquals(expectedIntent, connector.renderIntent)
                                assertEquals(3, connector.transform(0.5f, 0.4f, 0.3f).size)
                                connectors[keyIndex] = connector

                                if (intent == RenderIntent.Perceptual) {
                                    val converted = Color(0.5f, 0.4f, 0.3f, 1.0f, src).convert(dst)
                                    assertEquals(dst, converted.colorSpace)
                                    convertedColors[pairIndex] = converted.value.toLong()
                                }
                            }

                            connectors to convertedColors
                        }
                    )
                }

            val results = futures.map { it.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }

            for (keyIndex in 0 until totalKeys) {
                val intentIndex = keyIndex / totalPairs
                val pairIndex = keyIndex % totalPairs
                val src = colorSpaces[pairIndex / numColorSpaces]
                val dst = colorSpaces[pairIndex % numColorSpaces]
                val intent = intents[intentIndex]
                val expectedConnector = src.connect(dst, intent)

                for ((connectors, _) in results) {
                    assertSame(expectedConnector, connectors[keyIndex])
                }
            }

            for (pairIndex in 0 until totalPairs) {
                val src = colorSpaces[pairIndex / numColorSpaces]
                val dst = colorSpaces[pairIndex % numColorSpaces]
                val expectedColor = Color(0.5f, 0.4f, 0.3f, 1.0f, src).convert(dst).value.toLong()

                for ((_, convertedColors) in results) {
                    assertEquals(expectedColor, convertedColors[pairIndex])
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }

    companion object {
        private const val THREAD_COUNT = 12
        private const val TIMEOUT_SECONDS = 60L

        /**
         * Returns the [index]-th positive integer (0-based) that is coprime to [modulus].
         *
         * Stepping through `[0, modulus)` by a stride coprime to [modulus] (`(startOffset + step *
         * stride) % modulus`) visits every index in `[0, modulus)` exactly once. Assigning each
         * worker thread a distinct [index] gives each thread a different traversal order over all
         * built-in color-space and render-intent keys, increasing contention across concurrent
         * cache insertions and lookups.
         */
        private fun coprimeStride(modulus: Int, index: Int): Int {
            var remaining = index
            var candidate = 1
            while (true) {
                if (gcd(candidate, modulus) == 1) {
                    if (remaining == 0) {
                        return candidate
                    }
                    remaining--
                }
                candidate++
            }
        }

        private fun gcd(a: Int, b: Int): Int {
            var x = a
            var y = b
            while (y != 0) {
                val next = x % y
                x = y
                y = next
            }
            return x
        }
    }
}
