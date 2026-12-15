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

package androidx.test.shell

import android.os.ParcelFileDescriptor
import androidx.kruth.assertThat
import androidx.test.filters.SmallTest
import androidx.test.shell.internal.ShellInstaller
import androidx.test.shell.internal.command
import androidx.test.shell.internal.toHexStringLower
import androidx.test.shell.internal.uiAutomation
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test

@SmallTest
class ShellInstallerSecurityTest {

    @Test
    fun installedBinaryHasRestrictedPermissionsOwnerAndContentHash() {
        val path = ShellInstaller.shellExecutableFile.absolutePath
        assertThat(path).matches("^/data/local/tmp/socket-shell-[0-9a-f]{16}$")

        val expectedOwner = command("id -un", isFailureBlock = { false }).trim()
        val lsParts = command("ls -l $path", isFailureBlock = { false }).trim().split(Regex("\\s+"))
        assertThat(lsParts.size).isAtLeast(4)
        assertThat(lsParts[0]).isEqualTo("-rwx------")
        assertThat(lsParts[2]).isEqualTo(expectedOwner)

        val installedBytes =
            ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("cat $path"))
                .use { it.readBytes() }
        val actualDigestPrefix = ShellInstaller.sha256(installedBytes).toHexStringLower().take(16)
        assertThat(path).endsWith("-$actualDigestPrefix")
    }

    @Test
    fun installAbortsAndCleansUpOnDigestMismatch() {
        val payload = "dummy-binary-payload".toByteArray()
        val wrongDigest = ByteArray(32) { 0x5A }
        val target = File("/data/local/tmp/socket-shell-mismatch-test-${System.nanoTime()}")
        val tmpFilesBefore =
            listTmpDirEntries().filter { it.startsWith("socket-shell-") && it.endsWith(".tmp") }
        try {
            assertThrows(SecurityException::class.java) {
                ShellInstaller.install(
                    binaryBytes = payload,
                    expectedSha256 = wrongDigest,
                    outputFile = target,
                )
            }
            val entriesAfter = listTmpDirEntries()
            assertThat(entriesAfter).doesNotContain(target.name)
            assertThat(
                    entriesAfter.filter { it.startsWith("socket-shell-") && it.endsWith(".tmp") }
                )
                .isEqualTo(tmpFilesBefore)
        } finally {
            command("rm -f ${target.absolutePath}", isFailureBlock = { false })
        }
    }

    private fun listTmpDirEntries(): List<String> =
        command("ls /data/local/tmp", isFailureBlock = { false }).lines()
}
