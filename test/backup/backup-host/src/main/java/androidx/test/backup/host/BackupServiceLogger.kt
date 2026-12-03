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

import com.android.tools.environment.Logger as StudioLogger
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Logs the messages of Android Studio's backup service through `java.util.logging`, like the rest
 * of this library, with debug messages at [Level.FINE].
 *
 * Verbose package dumps and oversized command outputs logged at debug level are summarized or
 * truncated so they do not crowd out backup and restore diagnostics in the bounded host log.
 */
internal class BackupServiceLogger(name: String) : StudioLogger {

    private val logger = Logger.getLogger(name)
    private val suppressIndentedLines = ThreadLocal<Boolean>()

    override fun error(message: String, throwable: Throwable?) {
        suppressIndentedLines.remove()
        logger.log(Level.SEVERE, message, throwable)
    }

    override fun warn(message: String, throwable: Throwable?) {
        suppressIndentedLines.remove()
        logger.log(Level.WARNING, message, throwable)
    }

    override fun info(message: String, throwable: Throwable?) {
        suppressIndentedLines.remove()
        logger.log(Level.INFO, message, throwable)
    }

    override fun debug(message: String, throwable: Throwable?) {
        if (!logger.isLoggable(Level.FINE)) return
        if (message.startsWith("  ") && suppressIndentedLines.get() == true) {
            return
        }
        suppressIndentedLines.remove()

        val commandMatch = EXECUTED_COMMAND_HEADER.find(message)
        if (commandMatch != null) {
            val command = commandMatch.groupValues[2]
            val firstLine = message.substringBefore('\n')
            if (
                command.startsWith("dumpsys package") &&
                    '\n' in message &&
                    firstLine.contains("Exit code: 0")
            ) {
                suppressIndentedLines.set(true)
                logger.log(
                    Level.FINE,
                    "$firstLine [output omitted: ${message.length} chars]",
                    throwable,
                )
                return
            }
            if (message.length > MAX_DEBUG_MESSAGE_CHARS) {
                suppressIndentedLines.set(true)
                logger.log(Level.FINE, truncateMessage(message, MAX_DEBUG_MESSAGE_CHARS), throwable)
                return
            }
        }

        logger.log(Level.FINE, truncateMessage(message, MAX_DEBUG_MESSAGE_CHARS), throwable)
    }

    /**
     * Whether debug messages are logged. The backup service checks it before it formats the output
     * of every command it runs.
     */
    override val isDebugEnabled: Boolean
        get() = logger.isLoggable(Level.FINE)

    internal companion object {
        const val MAX_DEBUG_MESSAGE_CHARS = 4 * 1024

        private val EXECUTED_COMMAND_HEADER = Regex("""^Executed on '([^']*)': '([^']*)'""")

        internal fun truncateMessage(message: String, maxChars: Int): String {
            if (message.length <= maxChars) return message
            var cut = maxChars
            if (cut > 0 && message[cut - 1].isHighSurrogate()) {
                cut--
            }
            return "${message.substring(0, cut)}... [truncated ${message.length - cut} chars]"
        }
    }
}
