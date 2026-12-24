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

package androidx.test.backup

import android.util.Log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class CoverageAgentTest {

    @Before
    fun setUp() {
        FakeCoverageTracker.onDump = {}
    }

    @Test
    fun saveCoverageData_makesTheAgentSaveIt() {
        var dumps = 0
        FakeCoverageTracker.onDump = { dumps++ }

        saveCoverageData { FakeCoverageTracker::class.java }

        assertEquals(1, dumps)
    }

    @Test
    fun saveCoverageData_withoutAgentInTheProcess_doesNothing() {
        saveCoverageData()

        assertEquals(emptyList<Any>(), warnings())
    }

    @Test
    fun saveCoverageData_logsWhyTheAgentFailed() {
        val failure = UnsatisfiedLinkError("No implementation found")
        FakeCoverageTracker.onDump = { throw failure }

        saveCoverageData { FakeCoverageTracker::class.java }

        assertSame(failure, warnings().single().throwable.cause)
    }

    private fun warnings() =
        ShadowLog.getLogsForTag("BackupRestoreTestRunner").filter { it.type == Log.WARN }
}

/** Has the method of the `CoverageTracker` class of the agent that this library calls. */
object FakeCoverageTracker {
    var onDump: () -> Unit = {}

    @JvmStatic fun dumpCoverageData() = onDump()
}
