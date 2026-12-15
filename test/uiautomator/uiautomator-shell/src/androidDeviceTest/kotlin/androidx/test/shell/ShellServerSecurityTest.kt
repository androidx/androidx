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
import androidx.test.filters.MediumTest
import androidx.test.shell.internal.ShellInstaller
import androidx.test.shell.internal.command
import androidx.test.shell.internal.uiAutomation
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertThrows
import org.junit.Test

@MediumTest
class ShellServerSecurityTest {

    private val loopbackAddr: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

    @Test
    fun unauthenticatedRawSocketsRejected() {
        ShellServer.start().use { server ->
            val markerFile = "/data/local/tmp/unauth_marker_${System.nanoTime()}"
            connectSingle(server.stdInSocketPort).use { inSock ->
                connectSingle(server.stdOutSocketPort).use {
                    connectSingle(server.stdErrSocketPort).use {
                        inSock.outputStream.apply {
                            write("touch $markerFile\necho pwned\nexit\n".toByteArray())
                            flush()
                        }
                        // Payload is >= 41 bytes with invalid token, so daemon rejects stdin
                        // immediately; stdout/stderr are not accepted until stdin authenticates.
                        assertClosedWithoutOutput(inSock, timeoutMs = 2000)
                    }
                }
            }

            server.newProcess().use { process ->
                process.writeLine("test -e $markerFile && echo EXISTS || echo CLEAN")
                assertThat(process.stdOut.bufferedReader().readLine()).isEqualTo("CLEAN")
            }
        }
    }

    @Test
    fun malformedAndPartialHandshakesRejected() {
        ShellServer.start().use { server ->
            connectSingle(server.stdInSocketPort).use { sock ->
                writeHandshake(sock, ByteArray(32) { 0x42 }, ByteArray(8) { 0x11 }, role = 0)
                assertClosedWithoutOutput(sock)
            }
            connectSingle(server.stdInSocketPort).use { sock ->
                sock.outputStream.apply {
                    write(ByteArray(512) { 0x5A })
                    flush()
                }
                assertClosedWithoutOutput(sock)
            }
            connectSingle(server.stdInSocketPort).use { sock ->
                sock.outputStream.apply {
                    write(ByteArray(10) { 0x01 })
                    flush()
                }
                assertClosedWithoutOutput(sock, timeoutMs = 2000)
            }
        }
    }

    @Test
    fun rogueStdoutStderrCannotHijackLegitimateSession() {
        ShellServer.start(connectTimeoutMs = 3000L).use { server ->
            connectSingle(server.stdOutSocketPort).use { rogueOut ->
                connectSingle(server.stdErrSocketPort).use { rogueErr ->
                    val bogusToken = ByteArray(32) { 0x77 }
                    val bogusSession = ByteArray(8) { 0x88.toByte() }
                    writeHandshake(rogueOut, bogusToken, bogusSession, role = 1)
                    writeHandshake(rogueErr, bogusToken, bogusSession, role = 2)

                    server.newProcess().use { process ->
                        process.writeLine("echo legit_out; echo legit_err >&2")
                        assertThat(process.stdOut.bufferedReader().readLine())
                            .isEqualTo("legit_out")
                        assertThat(process.stdErr.bufferedReader().readLine())
                            .isEqualTo("legit_err")
                    }

                    assertClosedWithoutOutput(rogueOut)
                    assertClosedWithoutOutput(rogueErr)
                }
            }
        }
    }

    @Test
    fun wrongRoleRejectedAndSecretsNotLeaked() {
        val cmd = "${ShellInstaller.shellExecutableFile.absolutePath} 1 0 0 0"
        val line =
            ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(cmd))
                .bufferedReader()
                .use { it.readLine() }
                .trim()
        val parts = line.split(' ')
        assertThat(parts).hasSize(6)

        val pid = parts[0].toInt()
        val inPort = parts[1].toInt()
        val clientToken = ShellServer.decodeHex32(parts[4])
        val tokenHex = parts[4]
        val ackHex = parts[5]
        try {
            // Valid token but wrong role byte (1 instead of 0 on stdin port) must be rejected.
            connectSingle(inPort).use { sock ->
                writeHandshake(sock, clientToken, ByteArray(8) { 0x01 }, role = 1)
                assertClosedWithoutOutput(sock)
            }

            val cmdline =
                command("cat /proc/$pid/cmdline", isFailureBlock = { false }).replace('\u0000', ' ')
            assertThat(cmdline).contains("1 0 0 0")
            assertThat(cmdline).doesNotContain(tokenHex)
            assertThat(cmdline).doesNotContain(ackHex)

            val logcat = command("logcat -d -s NativeShellProcess", isFailureBlock = { false })
            assertThat(logcat).contains("Starting native shell")
            assertThat(logcat).doesNotContain(tokenHex)
            assertThat(logcat).doesNotContain(ackHex)
        } finally {
            command("kill -TERM $pid", isFailureBlock = { false })
        }
    }

    @Test
    fun explicitPortsWorkAndEnforceAuthentication() {
        val tempSockets = List(3) { ServerSocket(0, 1, loopbackAddr) }
        val ports = tempSockets.map { it.localPort }
        tempSockets.forEach { it.close() }

        ShellServer.start(
                stdInSocketPort = ports[0],
                stdOutSocketPort = ports[1],
                stdErrSocketPort = ports[2],
            )
            .use { server ->
                assertThat(server.stdInSocketPort).isEqualTo(ports[0])
                assertThat(server.stdOutSocketPort).isEqualTo(ports[1])
                assertThat(server.stdErrSocketPort).isEqualTo(ports[2])

                connectSingle(ports[0]).use { sock ->
                    writeHandshake(sock, ByteArray(32) { 0x12 }, ByteArray(8), role = 0)
                    assertClosedWithoutOutput(sock)
                }

                server.newProcess().use { process ->
                    process.writeLine("echo explicit_ok")
                    assertThat(process.stdOut.bufferedReader().readLine()).isEqualTo("explicit_ok")
                }
            }
    }

    @Test
    fun repeatedStartCloseConcurrencyAndBinaryTransparency() {
        repeat(6) { idx ->
            ShellServer.start().use { server ->
                if (idx % 2 == 0) {
                    server.newProcess().use { process ->
                        process.writeLine("echo cycle_$idx")
                        assertThat(process.stdOut.bufferedReader().readLine())
                            .isEqualTo("cycle_$idx")
                    }
                }
            }
        }

        // Concurrent newProcess calls + sleep > connectTimeoutMs (proves soTimeout=0 restored) +
        // raw binary transparency across handshake boundary.
        ShellServer.start(connectTimeoutMs = 400L).use { server ->
            val executor = Executors.newFixedThreadPool(4)
            try {
                val tasks =
                    (0 until 4).map { idx ->
                        Callable {
                            repeat(3) { iter ->
                                val marker = "t_${idx}_$iter"
                                server.newProcess().use { process ->
                                    process.writeLine("echo $marker")
                                    assertThat(process.stdOut.bufferedReader().readLine())
                                        .isEqualTo(marker)
                                }
                            }
                        }
                    }
                executor.invokeAll(tasks, 20, TimeUnit.SECONDS).forEach { it.get() }
            } finally {
                executor.shutdownNow()
            }

            server.newProcess().use { process ->
                process.writeLine("sleep 1; echo after_sleep")
                assertThat(process.stdOut.bufferedReader().readLine()).isEqualTo("after_sleep")
            }

            val expected = byteArrayOf(0x00, 0x01, 0x7F, 0x80.toByte(), 0xFF.toByte())
            server.newProcess().use { process ->
                process.writeLine("/system/bin/printf '\\000\\001\\177\\200\\377'; exit")
                assertThat(process.stdOut.readBytes()).isEqualTo(expected)
            }
        }
    }

    @Test
    fun invalidArgumentsAndCloseIdempotency() {
        assertThrows(IllegalArgumentException::class.java) {
            ShellServer.start(stdInSocketPort = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ShellServer.start(stdOutSocketPort = 70000)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ShellServer.start(connectTimeoutMs = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ShellServer.decodeHex32("+a" + "0".repeat(62))
        }

        val server = ShellServer.start()
        server.close()
        server.close()
        assertThrows(IllegalStateException::class.java) { server.newProcess() }
    }

    private fun connectSingle(port: Int): Socket =
        Socket().apply {
            tcpNoDelay = true
            connect(InetSocketAddress(loopbackAddr, port), 2000)
        }

    private fun writeHandshake(
        socket: Socket,
        token: ByteArray,
        sessionId: ByteArray,
        role: Byte,
    ) {
        socket.outputStream.apply {
            write(token + sessionId + role)
            flush()
        }
    }

    private fun assertClosedWithoutOutput(socket: Socket, timeoutMs: Int = 1000) {
        socket.soTimeout = timeoutMs
        try {
            val n = socket.inputStream.read(ByteArray(64))
            assertThat(n).isEqualTo(-1)
        } catch (e: SocketTimeoutException) {
            throw AssertionError(
                "Expected daemon to close socket without output, but timed out.",
                e,
            )
        } catch (_: IOException) {
            // Connection reset by peer also confirms rejection without output.
        }
    }
}
