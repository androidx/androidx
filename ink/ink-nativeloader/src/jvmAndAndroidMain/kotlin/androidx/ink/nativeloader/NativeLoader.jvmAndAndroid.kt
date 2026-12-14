/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.nativeloader

import androidx.annotation.RestrictTo
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlin.concurrent.Volatile

/**
 * Native code loader for Android and JVM.
 *
 * Supporting both in a single loader lets Android code load the host-platform library when executed
 * on a non-Android JVM (such as Android host tests), provided the host library resources are on the
 * test classpath.
 */
@InkInternalOnlyApi
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
actual public object NativeLoader {
    @Volatile private var loaded = false

    private val osName: String
        get() = System.getProperty("os.name")?.lowercase(Locale.US) ?: error("Cannot read osName")

    private val osArch: String
        get() = System.getProperty("os.arch")?.lowercase(Locale.US) ?: error("Cannot read osArch")

    private val platform: String
        get() =
            when {
                osName.contains("linux") && osArch == "amd64" -> "linux-x86_64"
                osName.contains("linux") && osArch == "aarch64" -> "linux-aarch64"
                osName.contains("mac") && osArch == "aarch64" -> "macos-arm64"
                else -> error("Unsupported platform: $osName, $osArch")
            }

    private fun isDalvik(): Boolean =
        "dalvik".equals(System.getProperty("java.vm.name"), ignoreCase = true)

    actual public fun load() {
        // Fast bail-out before grabbing a lock if we don't need to.
        if (loaded) return

        synchronized(this) {
            // Double-check in the synchronized block in case something got there after first check.
            if (loaded) return
            if (isDalvik()) {
                System.loadLibrary("ink")
            } else {
                loadFromClasspathResource()
            }
            loaded = true
        }
    }

    // Only called on non-Android JVMs (when !isDalvik()), so java.nio.file.Files is available even
    // though Android minSdk is below 26.
    @Suppress("NewApi")
    private fun loadFromClasspathResource() {
        // On the JVM we need to find the correct libink library file in the classpath resources,
        // copy it out to a tempfile, and load it directly.
        //
        // See NativeLibraryLoader under sqlite/sqlite-bundled for a similar system.
        val tempFile = Files.createTempFile("libink.so", null).apply { toFile().deleteOnExit() }
        val resourcePath = "$platform/libink.so"
        checkNotNull(NativeLoader::class.java.classLoader!!.getResourceAsStream(resourcePath)) {
                "Could not find resource $resourcePath"
            }
            .use { resourceStream ->
                Files.copy(resourceStream, tempFile, StandardCopyOption.REPLACE_EXISTING)
            }
        @Suppress("UnsafeDynamicallyLoadedCode") System.load(tempFile.toFile().canonicalPath)
    }
}
