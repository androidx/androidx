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

package androidx.room3.compiler.processing

import androidx.room3.compiler.codegen.XClassName
import androidx.room3.compiler.codegen.XTypeName
import androidx.room3.compiler.processing.javac.JavacBasicAnnotationProcessor
import androidx.room3.compiler.processing.ksp.KspBasicAnnotationProcessor
import java.io.File
import java.net.URLClassLoader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/** Tests that processors can be initialized in parallel in a shared class loader. */
@RunWith(JUnit4::class)
class ParallelInitializationTest {
    @Test
    fun kspProcessor() {
        assertInitializesInParallel(KspBasicAnnotationProcessor::class.java.name)
    }

    @Test
    fun javacProcessor() {
        assertInitializesInParallel(JavacBasicAnnotationProcessor::class.java.name)
    }

    private fun assertInitializesInParallel(processorName: String) {
        val classpath =
            System.getProperty("java.class.path")
                .split(File.pathSeparator)
                .map { File(it).toURI().toURL() }
                .toTypedArray()
        repeat(ATTEMPTS) { attempt ->
            // Classes are only initialized once per class loader, so use a new one each time.
            URLClassLoader(classpath, ClassLoader.getPlatformClassLoader()).use { classLoader ->
                val barrier = CyclicBarrier(2)
                val results =
                    listOf(XTypeName::class.java.name, XClassName::class.java.name).map { name ->
                        val result = CompletableFuture<Class<*>>()
                        val thread = Thread {
                            try {
                                barrier.await()
                                Class.forName(processorName, true, classLoader)
                                result.complete(Class.forName(name, true, classLoader))
                            } catch (t: Throwable) {
                                result.completeExceptionally(t)
                            }
                        }
                        // Threads stuck in class initialization can't be interrupted.
                        thread.isDaemon = true
                        thread.start()
                        result
                    }
                results.forEach {
                    try {
                        it.get(30, TimeUnit.SECONDS)
                    } catch (_: TimeoutException) {
                        fail("Class initialization deadlocked on attempt ${attempt + 1}")
                    }
                }
            }
        }
    }

    private companion object {
        const val ATTEMPTS = 20
    }
}
