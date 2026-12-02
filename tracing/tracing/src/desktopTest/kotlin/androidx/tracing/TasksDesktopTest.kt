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

import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

class TasksDesktopTest {
    @Test
    internal fun testParseProcThreadSelfTargetValid() {
        assertEquals(67890L, parseProcThreadSelfTarget("12345/task/67890"))
        assertEquals(1L, parseProcThreadSelfTarget("1/task/1"))
    }

    @Test
    internal fun testParseProcThreadSelfTargetInvalid() {
        assertNull(parseProcThreadSelfTarget(""))
        assertNull(parseProcThreadSelfTarget("12345"))
        assertNull(parseProcThreadSelfTarget("12345/task/"))
        assertNull(parseProcThreadSelfTarget("12345/task/not-a-number"))
        assertNull(parseProcThreadSelfTarget("12345/task/0"))
        assertNull(parseProcThreadSelfTarget("12345/task/-1"))
    }

    @Test
    internal fun testCurrentTaskIdMatchesProcTaskOnLinux() {
        assumeTrue(System.getProperty("os.name")?.lowercase()?.contains("linux") == true)
        val pid = ProcessHandle.current().pid()
        val tid = currentTaskId()
        assertEquals(tid, currentTaskId())
        assertTrue(
            Files.isDirectory(Paths.get("/proc/$pid/task/$tid")),
            "Expected /proc/$pid/task/$tid to exist for current thread",
        )

        val workerTid1 = AtomicLong(-1L)
        val workerTid2 = AtomicLong(-1L)
        val worker1InProc = booleanArrayOf(false)
        val worker2InProc = booleanArrayOf(false)
        val t1 = Thread {
            val id = currentTaskId()
            workerTid1.set(id)
            worker1InProc[0] = Files.isDirectory(Paths.get("/proc/$pid/task/$id"))
        }
        val t2 = Thread {
            val id = currentTaskId()
            workerTid2.set(id)
            worker2InProc[0] = Files.isDirectory(Paths.get("/proc/$pid/task/$id"))
        }
        t1.start()
        t2.start()
        t1.join()
        t2.join()

        assertTrue(worker1InProc[0], "Expected /proc/$pid/task/${workerTid1.get()} to exist")
        assertTrue(worker2InProc[0], "Expected /proc/$pid/task/${workerTid2.get()} to exist")
        assertNotEquals(tid, workerTid1.get())
        assertNotEquals(tid, workerTid2.get())
        assertNotEquals(workerTid1.get(), workerTid2.get())
    }
}
