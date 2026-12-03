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

import java.io.IOException
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

class BackupServiceLoggerTest {

    private val julLogger = Logger.getLogger(LOGGER_NAME)
    private val records = mutableListOf<LogRecord>()
    private val recorder =
        object : Handler() {
            override fun publish(record: LogRecord) {
                records += record
            }

            override fun flush() {}

            override fun close() {}
        }

    @Before
    fun recordLogs() {
        julLogger.addHandler(recorder)
        julLogger.useParentHandlers = false
    }

    @After
    fun stopRecordingLogs() {
        julLogger.removeHandler(recorder)
        julLogger.useParentHandlers = true
        julLogger.level = null
    }

    @Test
    fun logsEachSeverityAtTheMatchingLevel() {
        julLogger.level = Level.ALL
        val failure = IOException("Device offline")
        val logger = BackupServiceLogger(LOGGER_NAME)

        logger.error("error", failure)
        logger.warn("warning")
        logger.info("info")
        logger.debug("debug")

        assertEquals(
            listOf(Level.SEVERE, Level.WARNING, Level.INFO, Level.FINE),
            records.map { it.level },
        )
        assertEquals(listOf("error", "warning", "info", "debug"), records.map { it.message })
        assertEquals(listOf(failure, null, null, null), records.map { it.thrown })
    }

    @Test
    fun debugIsEnabledOnlyWhenFineMessagesAreLogged() {
        val logger = BackupServiceLogger(LOGGER_NAME)

        julLogger.level = Level.INFO
        assertFalse(logger.isDebugEnabled)
        logger.debug("dropped")
        assertEquals(emptyList(), records)

        julLogger.level = Level.FINE
        assertTrue(logger.isDebugEnabled)
    }

    @Test
    fun omitsVerboseDumpsysPackageOutputAndSuppressesItsIndentedContinuationLines() {
        julLogger.level = Level.FINE
        val logger = BackupServiceLogger(LOGGER_NAME)
        val dumpBody = buildString {
            append("Executed on 'emulator-5554': 'dumpsys package com.google.android.gms' ")
            append("Exit code: 0\nStdout:\nPackages:\n")
            repeat(200) { idx -> append("      android.permission.PERM_$idx: granted=true\n") }
        }

        logger.debug(dumpBody)
        dumpBody.lines().filter { it.isNotEmpty() }.forEach { logger.debug("  $it") }
        logger.debug(
            "Executed on 'emulator-5554': 'bmgr backupnow com.example.app' Exit code: 0\n" +
                "Stdout:\nPackage com.example.app with result: Success\n"
        )
        logger.debug("  Package com.example.app with result: Success")

        assertEquals(3, records.size, "${records.map { it.message }}")
        assertTrue(
            records[0]
                .message
                .startsWith(
                    "Executed on 'emulator-5554': 'dumpsys package com.google.android.gms' " +
                        "Exit code: 0 [output omitted:"
                ),
            records[0].message,
        )
        assertTrue(records[1].message.contains("bmgr backupnow com.example.app"))
        assertEquals("  Package com.example.app with result: Success", records[2].message)
    }

    @Test
    fun capsOversizedDebugOutputsAndKeepsFailedDumpsysPackageDetails() {
        julLogger.level = Level.FINE
        val logger = BackupServiceLogger(LOGGER_NAME)
        val bigOutput =
            "Executed on 'emulator-5554': 'bmgr restore 1 com.example.app' Exit code: 0\n" +
                "Stdout:\n" +
                "x".repeat(BackupServiceLogger.MAX_DEBUG_MESSAGE_CHARS + 500)

        logger.debug(bigOutput)
        logger.debug("  continuation line that must be skipped")
        logger.debug(
            "Executed on 'emulator-5554': 'dumpsys package com.google.android.gms' Exit code: 1\n" +
                "Stderr:\nCan't find service: package"
        )

        assertEquals(2, records.size, "${records.map { it.message }}")
        assertTrue(records[0].message.contains("... [truncated "), records[0].message)
        assertTrue(records[1].message.contains("Can't find service: package"), records[1].message)
    }

    @Test
    fun theStudioLoggerInterfaceComesOnlyFromBackupRestore() {
        val copies =
            javaClass.classLoader
                .getResources("com/android/tools/environment/Logger.class")
                .toList()

        assertEquals(1, copies.size, "$copies")
        assertTrue(copies.single().path.contains("backup-restore"), "${copies.single()}")
    }

    private companion object {
        const val LOGGER_NAME = "androidx.test.backup.host.BackupServiceLoggerTest"
    }
}
