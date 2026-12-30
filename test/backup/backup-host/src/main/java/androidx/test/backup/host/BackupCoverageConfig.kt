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

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties

/**
 * How the Android Gradle Plugin wants a test suite to collect the code coverage of the app.
 *
 * @property coverageDir the host directory for the coverage data
 * @property testPackageId the package of the test APK, which contains the coverage agent
 * @property classPrefix the start of the names of the classes to cover, with `/` between packages
 * @property classList the host file with the names of the classes to cover, or null to cover all
 *   classes with the [classPrefix]
 * @property hasBackupAgent whether the app has a backup agent of its own
 * @property isAgentSupported whether the version of the coverage agent has what this library needs
 */
internal class BackupCoverageConfig(
    val coverageDir: Path,
    val testPackageId: String,
    val classPrefix: String,
    val classList: Path?,
    val hasBackupAgent: Boolean,
    val isAgentSupported: Boolean,
) {
    companion object {
        /** Tells how the suite collects code coverage: [TYPE_ON_DEVICE_AGENT] or [TYPE_NONE]. */
        const val PROP_COVERAGE_TYPE = "com.android.agp.test.COVERAGE_TYPE"
        const val TYPE_ON_DEVICE_AGENT = "ON_THE_FLY"
        const val TYPE_NONE = "NONE"

        private const val PROP_COVERAGE_DIR = "com.android.junit.engine.coverage.dir"
        private const val PROP_TEST_PACKAGE_ID = "android-test.test-package-id"
        private const val PROP_BACKUP_AGENT = "com.android.agp.test.BACKUP_AGENT"
        private const val PROP_DUMP_ON_KILL = "com.android.tools.coverage.dumpOnKill"
        private const val PROP_INSTRUMENTATION_ARGS = "android-test.instrumentation-args"
        private const val ARG_CLASS_PREFIX = "com.android.tools.coverage.prefixes"
        private const val ARG_CLASS_LIST = "com.android.tools.coverage.classList"

        /**
         * Returns the configuration in [suiteProperties] for the app [applicationId] on the device
         * [serialNumber], or null if the suite doesn't collect the coverage of the app, for example
         * because it tests another app.
         */
        fun of(
            suiteProperties: Properties,
            applicationId: String,
            serialNumber: String,
        ): BackupCoverageConfig? {
            fun property(key: String) = BackupReportKeys.readProperty(suiteProperties, key)

            if (property(PROP_COVERAGE_TYPE) != TYPE_ON_DEVICE_AGENT) return null
            if (property(BackupReportKeys.INPUT_TESTED_APPLICATION_ID) != applicationId) return null
            val coverageDir =
                property("$PROP_COVERAGE_DIR[$serialNumber]")
                    ?: property(PROP_COVERAGE_DIR)
                    ?: return null
            val args = parseInstrumentationArgs(property(PROP_INSTRUMENTATION_ARGS).orEmpty())
            return BackupCoverageConfig(
                coverageDir = Paths.get(coverageDir),
                testPackageId = property(PROP_TEST_PACKAGE_ID).orEmpty(),
                classPrefix = args[ARG_CLASS_PREFIX].orEmpty(),
                // The plugin names the file even if the app has no classes to write to it.
                classList = args[ARG_CLASS_LIST]?.let { Paths.get(it) }?.takeIf(Files::exists),
                hasBackupAgent = property(PROP_BACKUP_AGENT) != null,
                isAgentSupported = property(PROP_DUMP_ON_KILL).toBoolean(),
            )
        }

        /**
         * Parses the instrumentation arguments that `InstrumentationArgs` of the Android Gradle
         * Plugin formats: `key=value` entries with commas between them, in which a backslash
         * escapes a comma, an equals sign and another backslash. An entry without an equals sign
         * continues the value before it, and the last value of a key counts.
         */
        internal fun parseInstrumentationArgs(args: String): Map<String, String> =
            INSTRUMENTATION_ARG.findAll(args).associate { match ->
                val (key, value) = match.destructured
                unescape(key) to unescape(value)
            }

        private fun unescape(text: String) = ESCAPED.replace(text.trim(), "$1")

        // The repeated groups are possessive, since Java matches others by recursion, which
        // overflows the stack if a value is long.
        private val INSTRUMENTATION_ARG =
            Regex("""((?:[^\\,=]++|\\.)++)=((?:[^\\,]++|\\.)*+(?:,(?:[^\\,=]++|\\.)*+(?=,|$))*+)""")

        private val ESCAPED = Regex("""\\([\\,=])""")
    }
}
