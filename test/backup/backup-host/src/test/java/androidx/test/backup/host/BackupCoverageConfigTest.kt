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

import java.nio.file.Paths
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupCoverageConfigTest {

    @get:Rule val tempDir = TemporaryFolder()

    private val classList by lazy { tempDir.newFile("classes.txt") }

    private val properties by lazy {
        Properties().apply {
            setProperty("com.android.agp.test.COVERAGE_TYPE", "ON_THE_FLY")
            setProperty("com.android.junit.engine.tested.application.id", PACKAGE)
            setProperty("com.android.junit.engine.coverage.dir", "/coverage")
            setProperty("android-test.test-package-id", "$PACKAGE.suite.test")
            setProperty("com.android.tools.coverage.dumpOnKill", "true")
            setProperty(
                "android-test.instrumentation-args",
                "com.android.tools.coverage.prefixes=com/example/app," +
                    "com.android.tools.coverage.classList=${classList.path}",
            )
        }
    }

    @Test
    fun readsWhatThePluginAsksFor() {
        val config = assertNotNull(config())

        assertEquals(Paths.get("/coverage"), config.coverageDir)
        assertEquals("$PACKAGE.suite.test", config.testPackageId)
        assertEquals("com/example/app", config.classPrefix)
        assertEquals(classList.toPath(), config.classList)
        assertTrue(config.isAgentSupported)
        assertFalse(config.hasBackupAgent)

        properties.setProperty("com.android.agp.test.BACKUP_AGENT", "$PACKAGE.MyBackupAgent")
        assertTrue(assertNotNull(config()).hasBackupAgent)
    }

    @Test
    fun readsTheInputsOfAnOlderPlugin() {
        properties.remove("android-test.test-package-id")
        properties.remove("com.android.tools.coverage.dumpOnKill")
        properties.remove("android-test.instrumentation-args")

        val config = assertNotNull(config())

        assertNull(config.classList)
        assertFalse(config.isAgentSupported)
    }

    /** The plugin names the file even if the app has no classes to write to it. */
    @Test
    fun ignoresAClassListThatDoesNotExist() {
        properties
        classList.delete()

        assertNull(assertNotNull(config()).classList)
    }

    @Test
    fun prefersTheCoverageDirectoryOfTheDevice() {
        properties.setProperty("com.android.junit.engine.coverage.dir[$FAKE_SERIAL]", "/device")

        assertEquals(Paths.get("/device"), config()?.coverageDir)
    }

    @Test
    fun isNullUnlessThePluginAsksForTheCoverageOfTheApp() {
        assertNull(config(applicationId = "com.other"))

        properties.setProperty("com.android.agp.test.COVERAGE_TYPE", "NONE")
        assertNull(config())

        properties.clear()
        assertNull(config())
    }

    @Test
    fun parsesInstrumentationArguments() {
        fun parse(args: String) = BackupCoverageConfig.parseInstrumentationArgs(args)

        assertEquals(emptyMap(), parse(""))
        assertEquals(mapOf("a" to "1", "b" to "x=y"), parse("a=1, b=x=y"))
        // The last value of a key counts.
        assertEquals(mapOf("a" to "2"), parse("a=1,a=2"))
        // Escaped characters, and an unescaped comma in a value.
        assertEquals(mapOf("a,b=c" to "1,2", "d" to "e\\"), parse("""a\,b\=c=1\,2,d=e\\"""))
        assertEquals(mapOf("a" to "1,2,3", "b" to ""), parse("a=1,2,3,b="))
        // Only some characters are escaped, so the path of a Windows host needs no escapes.
        assertEquals(mapOf("list" to """C:\classes.txt"""), parse("""list=C:\classes.txt"""))
        // Many characters, commas or escaped characters don't overflow the stack.
        val long = "x".repeat(100_000)
        assertEquals(mapOf("a" to long), parse("a=$long"))
        val list = List(100_000) { "x" }
        assertEquals(mapOf("a" to list.joinToString(",")), parse("a=" + list.joinToString(",")))
        assertEquals(mapOf("a" to list.joinToString(",")), parse("a=" + list.joinToString("\\,")))
    }

    private fun config(applicationId: String = PACKAGE) =
        BackupCoverageConfig.of(properties, applicationId, FAKE_SERIAL)

    private companion object {
        const val PACKAGE = "com.example.app"
    }
}
