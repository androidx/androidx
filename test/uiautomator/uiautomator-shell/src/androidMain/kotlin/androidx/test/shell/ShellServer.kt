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

package androidx.test.shell

import android.annotation.SuppressLint
import android.os.ParcelFileDescriptor
import androidx.test.shell.internal.ShellInstaller
import androidx.test.shell.internal.command
import androidx.test.shell.internal.uiAutomation
import java.io.EOFException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * A [ShellServer] starts a new long running process on device that is capable of establishing and
 * executing multiple concurrent [ShellProcess] with "/system/bin/sh". Each [ShellProcess]
 * represents an executing `sh` process. To interact with it, the 3 standard streams are exposed
 * (stdin, stdout, stderr) via [java.io.OutputStream]s and [java.io.InputStream]. At a high-level,
 * you can think of a [ShellServer] as a "factory" for [ShellProcess], which is useful to re-use for
 * performance, or to configure which ports [ShellServer] opens on-device.
 *
 * @see Shell.setShellServer
 */
public class ShellServer
private constructor(
    internal val stdInSocketPort: Int,
    internal val stdOutSocketPort: Int,
    internal val stdErrSocketPort: Int,
    private val connectTimeoutMs: Long,
    pid: Int,
    private val clientToken: ByteArray,
    private val serverAck: ByteArray,
) : AutoCloseable {

    private val lock = Any()
    private val processPid = AtomicReference<Int?>(pid)
    private var nextSessionId = 0L

    public companion object {

        private const val TOKEN_LEN = 32
        private const val SESSION_ID_LEN = 8
        private const val CLIENT_HANDSHAKE_LEN = TOKEN_LEN + SESSION_ID_LEN + 1
        private const val SERVER_ACK_LEN = TOKEN_LEN + 1

        private const val CONNECT_RETRY_DELAY_MS = 10L
        private const val MAX_PORT = 65535

        private val LOOPBACK_ADDR: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

        /**
         * Starts a new [ShellServer] with the given configuration.
         *
         * @param stdInSocketPort the port utilized for stdin. If not specified, an available port
         *   is chosen.
         * @param stdOutSocketPort the port utilized for stdout. If not specified, an available port
         *   is chosen.
         * @param stdErrSocketPort the port utilized for stderr. If not specified, an available port
         *   is chosen.
         * @param nativeLogs controls whether the native shell server should print logs.
         * @param connectTimeoutMs a timeout in millis to connect to the local shell server.
         * @return a started [ShellServer]
         */
        @JvmOverloads
        @JvmStatic
        public fun start(
            stdInSocketPort: Int = 0,
            stdOutSocketPort: Int = 0,
            stdErrSocketPort: Int = 0,
            nativeLogs: Boolean = false,
            connectTimeoutMs: Long = 1000L,
        ): ShellServer {
            val requestedPorts = intArrayOf(stdInSocketPort, stdOutSocketPort, stdErrSocketPort)
            requestedPorts.forEach {
                require(it in 0..MAX_PORT) { "Invalid socket port: $it" }
            }
            require(connectTimeoutMs > 0L) {
                "connectTimeoutMs must be positive, was $connectTimeoutMs"
            }

            val cmd =
                "${ShellInstaller.shellExecutableFile.absolutePath} " +
                    "${if (nativeLogs) 1 else 0} $stdInSocketPort $stdOutSocketPort $stdErrSocketPort"

            var parsedPid: Int? = null
            var clientToken: ByteArray? = null
            try {
                val line =
                    ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(cmd))
                        .bufferedReader()
                        .use { it.readLine() }
                        ?: throw EOFException("ShellServer exited before completing startup.")
                val parts = line.trim().split(' ')
                check(parts.size == 6) { "Invalid startup handshake field count: ${parts.size}." }

                val pid =
                    parts[0].toIntOrNull()?.takeIf { it > 0 }
                        ?: throw IllegalStateException("Invalid daemon PID in startup handshake.")
                parsedPid = pid

                val boundPorts =
                    IntArray(3) { i ->
                        val port =
                            parts[1 + i].toIntOrNull()?.takeIf { it in 1..MAX_PORT }
                                ?: throw IllegalStateException(
                                    "Invalid bound port in startup handshake."
                                )
                        check(requestedPorts[i] == 0 || port == requestedPorts[i]) {
                            "Bound port $port did not match requested port ${requestedPorts[i]}."
                        }
                        port
                    }
                check(boundPorts.toSet().size == 3) { "Daemon reported duplicate socket ports." }

                clientToken = decodeHex32(parts[4])
                val serverAck = decodeHex32(parts[5])

                return ShellServer(
                    stdInSocketPort = boundPorts[0],
                    stdOutSocketPort = boundPorts[1],
                    stdErrSocketPort = boundPorts[2],
                    connectTimeoutMs = connectTimeoutMs,
                    pid = pid,
                    clientToken = clientToken,
                    serverAck = serverAck,
                )
            } catch (throwable: Throwable) {
                parsedPid?.let {
                    val _ = runCatching { command("kill -TERM $it") }
                }
                clientToken?.fill(0)
                // executeShellCommand creates a ParcelFileDescriptor using createPipe().
                // However, that method can throw an exception, in which case the underlying
                // ParcelFileDescriptor can end up being `null`. This in turn, triggers an NPE.
                // Given the try block is well scoped, let's catch all exceptions instead.
                throw IllegalStateException(
                    "The shell server did not start correctly. " +
                        "Check logcat with tag `NativeShellProcess` for details.",
                    throwable,
                )
            }
        }

        internal fun decodeHex32(hex: String): ByteArray {
            require(
                hex.length == TOKEN_LEN * 2 &&
                    hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            ) {
                "Invalid hexadecimal secret."
            }
            return ByteArray(TOKEN_LEN) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }

        private fun remainingTimeoutMs(startNs: Long, timeoutNs: Long): Int {
            val remainingNs = timeoutNs - (System.nanoTime() - startNs)
            if (remainingNs <= 0L) {
                throw SocketTimeoutException("Timed out connecting to ShellServer.")
            }
            return ((remainingNs + 999_999L) / 1_000_000L)
                .coerceIn(1L, Int.MAX_VALUE.toLong())
                .toInt()
        }
    }

    /**
     * Turns off the [ShellServer]. After the closing, no more [ShellProcess] can be created.
     *
     * @throws IllegalStateException if the shell server did not stop cleanly.
     */
    override fun close() {
        val pid = processPid.getAndSet(null)
        try {
            if (
                pid != null && command("kill -TERM $pid", isFailureBlock = { false }).isNotBlank()
            ) {
                throw IllegalStateException("Failed to stop ShellServer.")
            }
        } finally {
            synchronized(lock) {
                clientToken.fill(0)
                serverAck.fill(0)
            }
        }
    }

    /** Creates a new [ShellProcess]. */
    public fun newProcess(): ShellProcess {
        synchronized(lock) {
            check(processPid.get() != null) {
                "Cannot create a new ShellProcess if ShellServer is not running."
            }

            val startNs = System.nanoTime()
            val timeoutNs =
                TimeUnit.MILLISECONDS.toNanos(connectTimeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()))

            val ports = intArrayOf(stdInSocketPort, stdOutSocketPort, stdErrSocketPort)
            val sockets = arrayOfNulls<Socket>(3)
            val handshakeBuf = ByteArray(CLIENT_HANDSHAKE_LEN)
            val ackBuf = ByteArray(SERVER_ACK_LEN)
            val expectedAck = serverAck.copyOf(SERVER_ACK_LEN)

            try {
                // Write all 3 handshakes before reading any serverAck (daemon spawns and sends
                // serverAck only after authenticating all 3 channels for the session).
                clientToken.copyInto(handshakeBuf)
                ByteBuffer.wrap(handshakeBuf, TOKEN_LEN, SESSION_ID_LEN).putLong(++nextSessionId)

                for (role in 0..2) {
                    sockets[role] =
                        connectAndSendHandshake(
                            ports[role],
                            handshakeBuf,
                            role.toByte(),
                            startNs,
                            timeoutNs,
                        )
                }
                for (role in 0..2) {
                    expectedAck[TOKEN_LEN] = role.toByte()
                    readAndVerifyServerAck(sockets[role]!!, ackBuf, expectedAck, startNs, timeoutNs)
                    sockets[role]!!.soTimeout = 0
                }

                return ShellProcess(sockets[0]!!, sockets[1]!!, sockets[2]!!)
            } catch (t: Throwable) {
                sockets.forEach {
                    val _ = runCatching { it?.close() }
                }
                throw t
            } finally {
                handshakeBuf.fill(0)
                ackBuf.fill(0)
                expectedAck.fill(0)
            }
        }
    }

    @SuppressLint("BanThreadSleep")
    private fun connectAndSendHandshake(
        port: Int,
        handshakeBuf: ByteArray,
        role: Byte,
        startNs: Long,
        timeoutNs: Long,
    ): Socket {
        while (true) {
            check(processPid.get() != null) {
                "Cannot create a new ShellProcess if ShellServer is not running."
            }
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(
                    InetSocketAddress(LOOPBACK_ADDR, port),
                    remainingTimeoutMs(startNs, timeoutNs),
                )
                handshakeBuf[TOKEN_LEN + SESSION_ID_LEN] = role
                socket.outputStream.write(handshakeBuf)
                socket.outputStream.flush()
                return socket
            } catch (_: ConnectException) {
                val _ = runCatching { socket.close() }
                val retryMs =
                    minOf(CONNECT_RETRY_DELAY_MS, remainingTimeoutMs(startNs, timeoutNs).toLong())
                Thread.sleep(retryMs)
            } catch (t: Throwable) {
                val _ = runCatching { socket.close() }
                throw t
            }
        }
    }

    private fun readAndVerifyServerAck(
        socket: Socket,
        ackBuf: ByteArray,
        expectedAck: ByteArray,
        startNs: Long,
        timeoutNs: Long,
    ) {
        // Read directly from raw InputStream (never BufferedInputStream) so initial shell output
        // after serverAck is never buffered away.
        val input = socket.inputStream
        var offset = 0
        while (offset < SERVER_ACK_LEN) {
            socket.soTimeout = remainingTimeoutMs(startNs, timeoutNs)
            val n = input.read(ackBuf, offset, SERVER_ACK_LEN - offset)
            if (n == -1) throw EOFException("ShellServer closed connection before serverAck.")
            offset += n
        }
        if (!MessageDigest.isEqual(ackBuf, expectedAck)) {
            throw SecurityException("ShellServer authentication failed: invalid serverAck.")
        }
    }
}
