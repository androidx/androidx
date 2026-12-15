/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.test.shell.internal

import android.app.UiAutomation
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Installs the native cli copying it from the library assets to /data/local/tmp. It supports non
 * primary users (except for api 30).
 */
internal object ShellInstaller {

    private const val INSTALL_DIR = "/data/local/tmp"
    private const val INSTALL_FILE_PREFIX = "socket-shell"

    val shellExecutableFile: File by lazy {
        val binaryBytes = inputStreamForFirstSupportedAbi().use { it.readBytes() }
        val expectedSha256 = sha256(binaryBytes)
        val digestPrefix = expectedSha256.toHexStringLower().substring(0, 16)
        val outputFile = File(INSTALL_DIR, "$INSTALL_FILE_PREFIX-$digestPrefix")
        install(binaryBytes = binaryBytes, expectedSha256 = expectedSha256, outputFile = outputFile)
        outputFile
    }

    internal fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    internal fun install(binaryBytes: ByteArray, expectedSha256: ByteArray, outputFile: File) {
        if (UserInfo.isUnsupportedNonPrimaryUser) {
            // In this case we cannot copy the binary to a location where it can be executed.
            throw IllegalStateException("Shell is not supported on non-primary users on API 30.")
        }

        val finalDestPath = outputFile.absolutePath
        val tmpDestPath = "$INSTALL_DIR/$INSTALL_FILE_PREFIX-${randomHexString(8)}.tmp"

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                stageViaPrivatePipe(binaryBytes = binaryBytes, tmpDestPath = tmpDestPath)
            } else {
                stageViaExternalMediaDir(binaryBytes = binaryBytes, tmpDestPath = tmpDestPath)
            }

            // Lock permissions to shell-only before verifying integrity, so untrusted apps cannot
            // modify the staged file during or after verification.
            command("chmod 0600 $tmpDestPath")

            val readBackBytes =
                ParcelFileDescriptor.AutoCloseInputStream(
                        uiAutomation.executeShellCommand("cat $tmpDestPath")
                    )
                    .use { it.readBytes() }
            if (!MessageDigest.isEqual(sha256(readBackBytes), expectedSha256)) {
                throw SecurityException(
                    "Installed shell binary failed SHA-256 integrity verification."
                )
            }

            command("chmod 0700 $tmpDestPath")
            command("mv -f $tmpDestPath $finalDestPath")
        } catch (t: Throwable) {
            val _ = runCatching { command("rm -f $tmpDestPath") }
            throw t
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun stageViaPrivatePipe(binaryBytes: ByteArray, tmpDestPath: String) {
        val descriptors =
            Api31Impl.executeShellCommandRw(uiAutomation, "cp /dev/stdin $tmpDestPath")
        val copyOutput =
            ParcelFileDescriptor.AutoCloseInputStream(descriptors[0]).use { outStream ->
                ParcelFileDescriptor.AutoCloseOutputStream(descriptors[1]).use { inStream ->
                    inStream.write(binaryBytes)
                    inStream.flush()
                }
                outStream.bufferedReader().readText()
            }
        if (copyOutput.isNotBlank()) {
            throw IllegalStateException("Failed to stream shell binary: $copyOutput")
        }

        // The file might still be in cache. Sync will force the writing.
        // Without this, trying to read the file just written may result in file not found.
        command("sync")
    }

    private fun stageViaExternalMediaDir(binaryBytes: ByteArray, tmpDestPath: String) {
        val tmpFile = File(instrumentationPackageMediaDir, randomHexString(8))
        val tmpPath = tmpFile.absolutePath
        check(tmpPath.none { it.isWhitespace() }) {
            "Staging path must not contain whitespace: $tmpPath"
        }
        try {
            tmpFile.outputStream().use { it.write(binaryBytes) }
            command("cp $tmpPath $tmpDestPath")
        } finally {
            tmpFile.delete()
        }
    }

    private fun inputStreamForFirstSupportedAbi(): InputStream {
        val unsupportedAbis = mutableListOf<String>()
        for (abi in Build.SUPPORTED_ABIS) {
            abi.trim().let {
                try {
                    return instrumentation.context.assets.open("$it/shell")
                } catch (_: IOException) {
                    unsupportedAbis.add(it)
                }
            }
        }
        val errorStr = unsupportedAbis.joinToString(separator = ", ") { "`$it`" }
        throw IOException("Shell native not found for abi $errorStr. ")
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private object Api31Impl {
        fun executeShellCommandRw(
            uiAutomation: UiAutomation,
            command: String,
        ): Array<ParcelFileDescriptor> = uiAutomation.executeShellCommandRw(command)
    }
}
