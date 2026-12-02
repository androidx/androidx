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

package androidx.tracing

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class ProcessTrackTest {
    @Test
    internal fun testCurrentThreadTrackOnlyCreatesOnceAcrossCacheMisses() {
        val context =
            TraceContext(
                sink = EmptyTraceSink,
                isGloballyEnabled = true,
                isCategoryEnabled = { true },
                isDebug = true,
            )
        val createCalls = AtomicInteger(0)
        val processTrack =
            object : ProcessTrack(context = context, id = 1, name = "test-process") {
                override fun getOrCreateThreadTrack(
                    id: Long,
                    kernelTaskId: Long,
                    name: String,
                ): ThreadTrack {
                    createCalls.incrementAndGet()
                    return super.getOrCreateThreadTrack(id, kernelTaskId, name)
                }
            }
        context.process = processTrack
        context.isProcessInitialized = true

        val threadCount = 4
        val executors = List(threadCount) { Executors.newSingleThreadExecutor() }
        try {
            val firstTracks = executors.map { executor ->
                executor.submit<ThreadTrack> { processTrack.currentThreadTrack() }.get()
            }
            // Repeatedly cycle through >2 threads to guarantee L1/L2 cache misses every round.
            repeat(3) {
                executors.forEachIndexed { index, executor ->
                    val track =
                        executor.submit<ThreadTrack> { processTrack.currentThreadTrack() }.get()
                    assertSame(firstTracks[index], track)
                }
            }
            assertEquals(threadCount, createCalls.get())
        } finally {
            executors.forEach { it.shutdownNow() }
            context.close()
        }
    }
}
