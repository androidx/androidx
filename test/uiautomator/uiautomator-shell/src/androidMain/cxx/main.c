/*
 * Copyright 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#define _GNU_SOURCE

#include <string.h>
#include <stdlib.h>
#include <unistd.h>
#include <signal.h>
#include <sys/types.h>
#include <sys/socket.h>
#include <sys/wait.h>
#include <android/log.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <errno.h>
#include <limits.h>
#include <stdint.h>
#include <fcntl.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <stdbool.h>
#include <stdio.h>
#include <time.h>

// Tag for Android logs
#define LOG_TAG "NativeShellProcess"

// Global verbose logs
static int verboselogs = 0;

// Define for logging function.
// LOGI is printed only when verbose logs is on, when starting the cli
#define LOGI(...)                                                        \
    do {                                                                 \
        if (verboselogs == 1) {                                          \
            __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__); \
        }                                                                \
    } while (0)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define NUM_ROLES 3
#define TOKEN_LEN 32
#define SESSION_ID_LEN 8
#define CLIENT_HANDSHAKE_LEN (TOKEN_LEN + SESSION_ID_LEN + 1)
#define SERVER_ACK_LEN (TOKEN_LEN + 1)

#define AUTH_TIMEOUT_MS 500
#define SESSION_TIMEOUT_MS 5000LL
#define ACK_TIMEOUT_MS 2000
#define LISTEN_BACKLOG 128

static int serverFds[NUM_ROLES] = {-1, -1, -1};
static uint8_t clientToken[TOKEN_LEN];
static uint8_t serverAck[TOKEN_LEN];

static void secureZero(void *ptr, size_t len) {
    volatile uint8_t *p = (volatile uint8_t *)ptr;
    while (len--) {
        *p++ = 0;
    }
}

static int constantTimeEquals(const uint8_t *a, const uint8_t *b, size_t len) {
    const volatile uint8_t *va = (const volatile uint8_t *)a;
    const volatile uint8_t *vb = (const volatile uint8_t *)b;
    volatile uint8_t diff = 0;
    for (size_t i = 0; i < len; i++) {
        diff |= (uint8_t)(va[i] ^ vb[i]);
    }
    return diff == 0;
}

static int64_t monotonicNowMs(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return (int64_t)ts.tv_sec * 1000LL + (int64_t)(ts.tv_nsec / 1000000L);
}

static int ioExactWithTimeout(int fd, uint8_t *buf, size_t len, int timeoutMs, bool isSend) {
    int64_t deadlineMs = monotonicNowMs() + timeoutMs;
    size_t offset = 0;
    while (offset < len) {
        int64_t remMs = deadlineMs - monotonicNowMs();
        if (remMs <= 0) return -1;

        struct pollfd pfd = {.fd = fd, .events = isSend ? POLLOUT : POLLIN, .revents = 0};
        int rc = poll(&pfd, 1, (remMs > INT_MAX) ? INT_MAX : (int)remMs);
        if (rc < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (rc == 0 || (pfd.revents & POLLNVAL)) return -1;

        ssize_t n = isSend ? send(fd, buf + offset, len - offset, MSG_NOSIGNAL | MSG_DONTWAIT)
                           : recv(fd, buf + offset, len - offset, MSG_DONTWAIT);
        if (n < 0) {
            if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) continue;
            return -1;
        }
        if (n == 0) return -1;
        offset += (size_t)n;
    }
    return 0;
}

static int generateSecrets(void) {
    int fd = open("/dev/urandom", O_RDONLY | O_CLOEXEC);
    if (fd == -1) {
        LOGE("open(/dev/urandom) failed: %s", strerror(errno));
        return -1;
    }
    uint8_t raw[TOKEN_LEN * 2];
    size_t offset = 0;
    while (offset < sizeof(raw)) {
        ssize_t n = read(fd, raw + offset, sizeof(raw) - offset);
        if (n < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (n == 0) break;
        offset += (size_t)n;
    }
    close(fd);
    if (offset != sizeof(raw)) {
        LOGE("Failed to read secrets from /dev/urandom: %s", strerror(errno));
        secureZero(raw, sizeof(raw));
        return -1;
    }
    memcpy(clientToken, raw, TOKEN_LEN);
    memcpy(serverAck, raw + TOKEN_LEN, TOKEN_LEN);
    secureZero(raw, sizeof(raw));
    return 0;
}

static void encodeHex(const uint8_t *src, size_t len, char *dst) {
    static const char kHex[] = "0123456789abcdef";
    for (size_t i = 0; i < len; i++) {
        dst[i * 2] = kHex[(src[i] >> 4) & 0x0F];
        dst[i * 2 + 1] = kHex[src[i] & 0x0F];
    }
}

/**
 * Creates a server socket on the given port (or an ephemeral port if 0).
 */
static int createSocket(uint16_t port, uint16_t *boundPortOut) {
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(port);
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);

    int fd = socket(AF_INET, SOCK_STREAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    if (fd == -1) {
        LOGE("socket(AF_INET, SOCK_STREAM) failed: %s", strerror(errno));
        return -1;
    }
    if (port != 0) {
        int reuse = 1;
        if (setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse)) == -1) {
            LOGE("setsockopt(SO_REUSEADDR) failed: %s", strerror(errno));
            close(fd);
            return -1;
        }
    }
    if (bind(fd, (struct sockaddr *)&addr, sizeof(addr)) == -1) {
        LOGE("bind() to port %u failed: %s", port, strerror(errno));
        close(fd);
        return -1;
    }

    struct sockaddr_in boundAddr;
    socklen_t boundLen = sizeof(boundAddr);
    memset(&boundAddr, 0, sizeof(boundAddr));
    if (getsockname(fd, (struct sockaddr *)&boundAddr, &boundLen) == -1 ||
        ntohs(boundAddr.sin_port) == 0) {
        LOGE("getsockname() failed: %s", strerror(errno));
        close(fd);
        return -1;
    }
    uint16_t boundPort = ntohs(boundAddr.sin_port);
    if (listen(fd, LISTEN_BACKLOG) == -1) {
        LOGE("listen() on port %u failed: %s", boundPort, strerror(errno));
        close(fd);
        return -1;
    }

    *boundPortOut = boundPort;
    LOGI("TCP server listening on port %u", boundPort);
    return fd;
}

/**
 * Accepts and authenticates a connection on the given listening socket.
 */
static int acceptAuthenticated(int serverFd, uint8_t expectedRole,
                               uint8_t sessionId[SESSION_ID_LEN],
                               bool matchSession, int64_t deadlineMs) {
    for (;;) {
        int pollTimeout = -1;
        if (deadlineMs > 0) {
            int64_t remMs = deadlineMs - monotonicNowMs();
            if (remMs <= 0) return -1;
            pollTimeout = (remMs > INT_MAX) ? INT_MAX : (int)remMs;
        }

        struct pollfd pfd = {.fd = serverFd, .events = POLLIN, .revents = 0};
        int rc = poll(&pfd, 1, pollTimeout);
        if (rc < 0) {
            if (errno == EINTR) continue;
            LOGE("poll() failed: %s", strerror(errno));
            return -1;
        }
        if (rc == 0 || (pfd.revents & POLLNVAL)) return -1;

        int cfd = accept4(serverFd, NULL, NULL, SOCK_CLOEXEC);
        if (cfd == -1) {
            if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK ||
                errno == ECONNABORTED || errno == EPROTO) {
                continue;
            }
            LOGE("accept4() failed: %s", strerror(errno));
            return -1;
        }

        int nodelay = 1;
        (void)setsockopt(cfd, IPPROTO_TCP, TCP_NODELAY, &nodelay, sizeof(nodelay));

        int rcvTimeoutMs = AUTH_TIMEOUT_MS;
        if (deadlineMs > 0) {
            int64_t remMs = deadlineMs - monotonicNowMs();
            if (remMs <= 0) {
                close(cfd);
                return -1;
            }
            if (remMs < rcvTimeoutMs) rcvTimeoutMs = (int)remMs;
        }

        uint8_t buf[CLIENT_HANDSHAKE_LEN];
        bool ok = ioExactWithTimeout(cfd, buf, CLIENT_HANDSHAKE_LEN, rcvTimeoutMs, false) == 0 &&
                  constantTimeEquals(buf, clientToken, TOKEN_LEN) != 0 &&
                  buf[TOKEN_LEN + SESSION_ID_LEN] == expectedRole &&
                  (!matchSession || memcmp(buf + TOKEN_LEN, sessionId, SESSION_ID_LEN) == 0);
        if (ok && !matchSession) {
            memcpy(sessionId, buf + TOKEN_LEN, SESSION_ID_LEN);
        }
        secureZero(buf, sizeof(buf));

        if (!ok) {
            LOGI("Rejecting unauthenticated connection on role=%u", (unsigned int)expectedRole);
            close(cfd);
            continue;
        }
        return cfd;
    }
}

/**
 * Parses the given argument to determine the socket server port.
 */
static int parsePortArg(const char *arg, uint16_t *portOut) {
    if (arg == NULL || arg[0] == '\0') {
        LOGE("Invalid port number provided");
        return -1;
    }
    unsigned long val = 0;
    for (const char *p = arg; *p != '\0'; p++) {
        if (*p < '0' || *p > '9') {
            LOGE("Invalid port number provided: %s", arg);
            return -1;
        }
        val = val * 10 + (unsigned long)(*p - '0');
        if (val > UINT16_MAX) {
            LOGE("Invalid port number provided: %s", arg);
            return -1;
        }
    }
    *portOut = (uint16_t)val;
    return 0;
}

/**
 * Reaps terminated child processes so they do not remain as zombies.
 */
static void handleSignalChildEnd(int sig) {
    (void)sig;
    int savedErrno = errno;
    int status;
    while (waitpid(-1, &status, WNOHANG) > 0) {}
    errno = savedErrno;
}

static int setupSignalHandlerChildEnd(void) {
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_handler = &handleSignalChildEnd;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = SA_RESTART | SA_NOCLDSTOP;
    if (sigaction(SIGCHLD, &sa, NULL) == -1) {
        LOGE("Error setting up SIGCHLD handler: %s", strerror(errno));
        return -1;
    }
    return 0;
}

static int writeStartupHandshake(const uint16_t boundPorts[NUM_ROLES]) {
    char buf[256];
    int n = snprintf(buf, sizeof(buf), "%ld %u %u %u ",
                     (long)getpid(),
                     (unsigned int)boundPorts[0],
                     (unsigned int)boundPorts[1],
                     (unsigned int)boundPorts[2]);
    if (n <= 0 || (size_t)n + TOKEN_LEN * 4 + 2 > sizeof(buf)) {
        return -1;
    }
    encodeHex(clientToken, TOKEN_LEN, buf + n);
    n += TOKEN_LEN * 2;
    buf[n++] = ' ';
    encodeHex(serverAck, TOKEN_LEN, buf + n);
    n += TOKEN_LEN * 2;
    buf[n++] = '\n';

    size_t offset = 0;
    int rc = 0;
    while (offset < (size_t)n) {
        ssize_t written = write(STDOUT_FILENO, buf + offset, (size_t)n - offset);
        if (written < 0) {
            if (errno == EINTR) continue;
            rc = -1;
            break;
        }
        if (written == 0) {
            rc = -1;
            break;
        }
        offset += (size_t)written;
    }
    secureZero(buf, sizeof(buf));
    return rc;
}

int main(int argc, char *argv[]) {
    // Ensure STDOUT_FILENO is open for the startup handshake and fds 0..2 are occupied so
    // server/session fds are always >= 3 (preventing dup2 collisions in the child).
    if (fcntl(STDOUT_FILENO, F_GETFD) == -1) {
        LOGE("STDOUT_FILENO is closed; cannot deliver startup handshake");
        return 1;
    }
    for (;;) {
        int fd = open("/dev/null", O_RDWR);
        if (fd < 0) return 1;
        if (fd > STDERR_FILENO) {
            close(fd);
            break;
        }
    }

    if (argc != 5) {
        LOGE("Usage: %s <verbose_logs: 0 or 1> <stdin_socket_port> "
             "<stdout_socket_port> <stderr_socket_port>",
             argc > 0 ? argv[0] : "socket-shell");
        return 1;
    }
    if (strcmp(argv[1], "0") != 0 && strcmp(argv[1], "1") != 0) {
        LOGE("Invalid verbose flag (expected 0 or 1)");
        return 1;
    }
    verboselogs = (argv[1][0] == '1');

    uint16_t requestedPorts[NUM_ROLES];
    for (int r = 0; r < NUM_ROLES; r++) {
        if (parsePortArg(argv[2 + r], &requestedPorts[r]) != 0) return 1;
    }

    if (setupSignalHandlerChildEnd() != 0 || generateSecrets() != 0) {
        return 1;
    }

    uint16_t boundPorts[NUM_ROLES] = {0, 0, 0};
    for (int r = 0; r < NUM_ROLES; r++) {
        serverFds[r] = createSocket(requestedPorts[r], &boundPorts[r]);
        if (serverFds[r] == -1) return 1;
    }

    LOGI("Starting native shell with stdin port: %u, stdout port: %u, stderr port: %u",
         boundPorts[0], boundPorts[1], boundPorts[2]);

    // Write startup handshake via raw stdout and keep STDOUT_FILENO open and silent afterwards
    // so UiAutomationConnection does not see EOF and terminate the daemon.
    if (writeStartupHandshake(boundPorts) != 0) {
        LOGE("Failed to write startup handshake: %s", strerror(errno));
        return 1;
    }

    for (;;) {
        uint8_t sessionId[SESSION_ID_LEN];
        int inFd = acceptAuthenticated(serverFds[0], 0, sessionId, false, 0);
        if (inFd == -1) continue;

        int64_t deadlineMs = monotonicNowMs() + SESSION_TIMEOUT_MS;
        int outFd = acceptAuthenticated(serverFds[1], 1, sessionId, true, deadlineMs);
        if (outFd == -1) {
            close(inFd);
            continue;
        }
        int errFd = acceptAuthenticated(serverFds[2], 2, sessionId, true, deadlineMs);
        if (errFd == -1) {
            close(outFd);
            close(inFd);
            continue;
        }

        LOGI("Authenticated session complete; spawning shell");
        pid_t childPid = fork();
        if (childPid == 0) {
            if (signal(SIGCHLD, SIG_DFL) == SIG_ERR) _exit(1);
            for (int r = 0; r < NUM_ROLES; r++) close(serverFds[r]);

            const int sessionFds[NUM_ROLES] = {inFd, outFd, errFd};
            for (int r = 0; r < NUM_ROLES; r++) {
                while (dup2(sessionFds[r], r) == -1) {
                    if (errno != EINTR) _exit(1);
                }
            }
            for (int r = 0; r < NUM_ROLES; r++) close(sessionFds[r]);

            uint8_t ackBuf[SERVER_ACK_LEN];
            memcpy(ackBuf, serverAck, TOKEN_LEN);
            for (int r = 0; r < NUM_ROLES; r++) {
                ackBuf[TOKEN_LEN] = (uint8_t)r;
                if (ioExactWithTimeout(r, ackBuf, SERVER_ACK_LEN, ACK_TIMEOUT_MS, true) != 0) {
                    _exit(1);
                }
            }
            secureZero(ackBuf, sizeof(ackBuf));
            secureZero(clientToken, TOKEN_LEN);
            secureZero(serverAck, TOKEN_LEN);

            LOGI("Starting child process shell");
            execl("/system/bin/sh", "sh", (char *)NULL);
            LOGE("execl() failed: %s", strerror(errno));
            _exit(127);
        }

        if (childPid == -1) {
            LOGE("fork() failed: %s", strerror(errno));
        }
        close(inFd);
        close(outFd);
        close(errFd);
    }
}
