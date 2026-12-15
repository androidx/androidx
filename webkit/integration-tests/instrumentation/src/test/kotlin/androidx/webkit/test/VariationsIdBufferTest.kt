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

package androidx.webkit.test

import androidx.webkit.internal.VariationsIdBuffer
import com.google.common.truth.Truth.assertThat
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertFailsWith
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class VariationsIdBufferTest {

    @Before
    fun setUp() {
        VariationsIdBuffer.resetForTesting()
    }

    @After
    fun tearDown() {
        VariationsIdBuffer.resetForTesting()
    }

    @Test
    fun preConsumerBufferingAndDeduplication() {
        assertThat(VariationsIdBuffer.hasConsumerForTesting()).isFalse()

        VariationsIdBuffer.add(100)
        VariationsIdBuffer.add(200)
        VariationsIdBuffer.add(100)

        val received = Collections.synchronizedList(mutableListOf<Int>())
        VariationsIdBuffer.setConsumer(Consumer { received.add(it) })

        assertThat(VariationsIdBuffer.hasConsumerForTesting()).isTrue()
        assertThat(received).containsExactly(100, 200)
    }

    @Test
    fun postConsumerDirectForwarding() {
        val received = mutableListOf<Int>()
        VariationsIdBuffer.setConsumer(Consumer { received.add(it) })

        VariationsIdBuffer.add(300)
        VariationsIdBuffer.add(400)

        assertThat(VariationsIdBuffer.hasConsumerForTesting()).isTrue()
        assertThat(received).containsExactly(300, 400).inOrder()
    }

    @Test
    fun setConsumerUpdatesExistingConsumer() {
        val firstReceived = mutableListOf<Int>()
        val secondReceived = mutableListOf<Int>()

        VariationsIdBuffer.add(50)
        VariationsIdBuffer.setConsumer(Consumer { firstReceived.add(it) })
        VariationsIdBuffer.add(100)

        VariationsIdBuffer.setConsumer(Consumer { secondReceived.add(it) })
        VariationsIdBuffer.add(200)

        assertThat(firstReceived).containsExactly(50, 100).inOrder()
        // Already-drained pre-startup ID 50 must not be replayed to the updated consumer.
        assertThat(secondReceived).containsExactly(200).inOrder()
    }

    @Test
    fun setConsumerNullThrowsAndPreservesBufferedIds() {
        VariationsIdBuffer.add(42)

        val setConsumerMethod =
            VariationsIdBuffer::class.java.getMethod("setConsumer", Consumer::class.java)
        val thrown =
            assertFailsWith<InvocationTargetException> {
                setConsumerMethod.invoke(null, null as Any?)
            }
        assertThat(thrown.cause).isInstanceOf(NullPointerException::class.java)
        assertThat(VariationsIdBuffer.hasConsumerForTesting()).isFalse()

        val received = mutableListOf<Int>()
        VariationsIdBuffer.setConsumer(Consumer { received.add(it) })

        assertThat(VariationsIdBuffer.hasConsumerForTesting()).isTrue()
        assertThat(received).containsExactly(42)
    }

    @Test
    fun concurrentAddAndSetConsumerDoesNotDropIds() {
        val threadCount = 4
        val idsPerThread = 250
        val expectedIds = mutableSetOf<Int>()
        for (t in 0 until threadCount) {
            for (i in 0 until idsPerThread) {
                expectedIds.add(t * 1000 + i)
            }
        }

        val received = ConcurrentHashMap.newKeySet<Int>()
        val startGate = CountDownLatch(1)
        val doneLatch = CountDownLatch(threadCount + 1)

        for (t in 0 until threadCount) {
            thread {
                try {
                    startGate.await()
                    for (i in 0 until idsPerThread) {
                        VariationsIdBuffer.add(t * 1000 + i)
                        if (i % 10 == 0) {
                            VariationsIdBuffer.add(t * 1000)
                        }
                    }
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        thread {
            try {
                startGate.await()
                VariationsIdBuffer.setConsumer(Consumer { received.add(it) })
            } finally {
                doneLatch.countDown()
            }
        }

        startGate.countDown()
        assertThat(doneLatch.await(10, TimeUnit.SECONDS)).isTrue()
        assertThat(VariationsIdBuffer.hasConsumerForTesting()).isTrue()
        assertThat(received).containsExactlyElementsIn(expectedIds)
    }

    @Test
    fun reflectionContractMatchesChromiumExpectations() {
        // Chromium's AndroidXSyntheticTrials reflects on this exact class name and method
        // signature, and webkit/proguard-rules.pro keeps them conditionally. Keep string literals
        // hardcoded here so automated renames or signature refactors fail this test.
        val clazz = Class.forName("androidx.webkit.internal.VariationsIdBuffer")
        assertThat(Modifier.isPublic(clazz.modifiers)).isTrue()

        val setConsumerMethod = clazz.getMethod("setConsumer", Consumer::class.java)
        assertThat(Modifier.isPublic(setConsumerMethod.modifiers)).isTrue()
        assertThat(Modifier.isStatic(setConsumerMethod.modifiers)).isTrue()
        assertThat(setConsumerMethod.returnType).isEqualTo(Void.TYPE)

        VariationsIdBuffer.add(100)
        VariationsIdBuffer.add(200)

        val received = mutableListOf<Int>()
        val consumer = Consumer<Int> { received.add(it) }
        setConsumerMethod.invoke(null, consumer)

        assertThat(received).containsExactly(100, 200)

        VariationsIdBuffer.add(300)
        assertThat(received).containsExactly(100, 200, 300)
    }
}
