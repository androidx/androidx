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

import androidx.annotation.RestrictTo
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

private val PROC_THREAD_SELF: Path = Paths.get("/proc/thread-self")
private val IS_LINUX: Boolean =
    System.getProperty("os.name")?.lowercase()?.contains("linux") == true

@Suppress("NOTHING_TO_INLINE")
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public actual inline fun currentTaskId(): Long = currentDesktopTaskId()

@PublishedApi
@Suppress("DEPRECATION")
internal fun currentDesktopTaskId(): Long {
    if (IS_LINUX) {
        try {
            // Kernel symlink resolves to "<pid>/task/<tid>" (Linux >= 3.17).
            val target = Files.readSymbolicLink(PROC_THREAD_SELF).toString()
            parseProcThreadSelfTarget(target)?.let {
                return it
            }
        } catch (_: Throwable) {
            // Fall through when /proc/thread-self is unavailable.
        }
    }
    return Thread.currentThread().id
}

internal fun parseProcThreadSelfTarget(target: String): Long? {
    val slash = target.lastIndexOf('/')
    if (slash < 0 || slash == target.lastIndex) return null
    return target.substring(slash + 1).toLongOrNull()?.takeIf { it > 0L }
}
