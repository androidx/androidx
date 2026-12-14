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

package androidx.build

import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.storage.BlobId
import com.google.cloud.storage.BlobInfo
import com.google.cloud.storage.StorageOptions
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val TESTING_API_BASE = "https://testing.googleapis.com/v1"
private const val CLOUD_PLATFORM_SCOPE = "https://www.googleapis.com/auth/cloud-platform"
private val GSON: Gson = GsonBuilder().disableHtmlEscaping().create()

private val TERMINAL_STATES =
    setOf(
        "FINISHED",
        "ERROR",
        "UNSUPPORTED_ENVIRONMENT",
        "INCOMPATIBLE_ENVIRONMENT",
        "INCOMPATIBLE_ARCHITECTURE",
        "CANCELLED",
        "INVALID",
    )

/** Configuration for running an Android instrumentation test matrix via FTL REST APIs. */
data class FtlRunConfig(
    val project: String,
    val resultsBucket: String,
    val appApk: String? = null,
    val testApk: String,
    val additionalApks: List<String> = emptyList(),
    val devices: List<String> = listOf("model=MediumPhone.arm,version=37"),
    val testTargets: List<String> = emptyList(),
    val testRunnerClass: String? = null,
    val useOrchestrator: Boolean? = null,
    val instrumentInPrivateComputeCore: Boolean = true,
    val envVars: List<String> = emptyList(),
    val directoriesToPull: List<String> = emptyList(),
    val testTimeout: String = "900s",
    val shardCount: Int? = null,
    val disablePerformanceMetrics: Boolean = true,
    val pollIntervalSeconds: Long = 15,
    val asyncMode: Boolean = false,
    val accessToken: String? = null,
    val credentialsPath: String? = null,
    val proxyUrl: String? = null,
)

/**
 * Invokes Firebase Test Lab Android instrumentation tests directly via the GCS and Testing v1 REST
 * APIs instead of shelling out to `gcloud`, enabling support for `instrumentInPrivateComputeCore`.
 */
class FtlApiRunner(private val proxySelector: ProxySelector? = null) {
    fun run(config: FtlRunConfig): Int {
        require(!(config.instrumentInPrivateComputeCore && config.useOrchestrator == true)) {
            "--instrument-in-private-compute-core cannot be combined with --use-orchestrator"
        }

        val activeProxySelector = proxySelector ?: resolveProxySelector(config.proxyUrl)
        val tokenProvider = TokenProvider(config.accessToken, config.credentialsPath)
        val quotaProject =
            tokenProvider.quotaProjectId?.takeIf { it.isNotBlank() } ?: config.project
        val (bucket, basePrefix) = parseGsUri(config.resultsBucket)
        val timestamp =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
                .withZone(ZoneOffset.UTC)
                .format(Instant.now())
        val runId = "$timestamp-${UUID.randomUUID().toString().replace("-", "").take(8)}"
        val runPrefix = if (basePrefix.isNotEmpty()) "$basePrefix/$runId" else runId
        val resultsGcs = "gs://$bucket/$runPrefix/results/"

        val appGcs =
            config.appApk?.let {
                ensureGcsUri(it, config.project, bucket, runPrefix, tokenProvider)
            }
        val testGcs = ensureGcsUri(config.testApk, config.project, bucket, runPrefix, tokenProvider)
        val additionalGcs =
            config.additionalApks.map {
                ensureGcsUri(it, config.project, bucket, runPrefix, tokenProvider)
            }

        val payloadJson = buildTestMatrixJson(config, appGcs, testGcs, additionalGcs, resultsGcs)
        val createUrl = "$TESTING_API_BASE/projects/${urlEncode(config.project)}/testMatrices"
        val created =
            GSON.fromJson(
                httpJson(
                    "POST",
                    createUrl,
                    tokenProvider,
                    quotaProject,
                    activeProxySelector,
                    payloadJson,
                ),
                TestMatrixResponse::class.java,
            )

        val matrixId =
            created.testMatrixId
                ?: error("Missing testMatrixId in CreateTestMatrix response: $created")
        println("Created TestMatrix: $matrixId")
        created.resultStorage?.resultsUrl?.let { println("Results URL: $it") }

        if (config.asyncMode) return 0

        val pollTimeoutMs =
            maxOf(parseTimeoutMillis(config.testTimeout) + 30 * 60_000L, 60 * 60_000L)
        val finalMatrix =
            pollMatrix(
                config.project,
                matrixId,
                tokenProvider,
                quotaProject,
                activeProxySelector,
                config.pollIntervalSeconds,
                pollTimeoutMs,
            )
        finalMatrix.resultStorage?.resultsUrl?.let { println("Results URL: $it") }

        val finalState = finalMatrix.state
        if (finalState != "FINISHED") {
            System.err.println(
                "Matrix failed: state=$finalState details=${finalMatrix.invalidMatrixDetails}"
            )
            return 1
        }

        val outcomeSummary = finalMatrix.outcomeSummary
        println("Matrix outcomeSummary: $outcomeSummary")

        val executions = finalMatrix.testExecutions.orEmpty()
        var anyFailed = outcomeSummary != "SUCCESS"
        for ((index, execution) in executions.withIndex()) {
            val execState = execution.state
            val errorMsg = execution.testDetails?.errorMessage
            val suffix = if (errorMsg != null) " ($errorMsg)" else ""
            println("Execution #$index: state=$execState$suffix")
            if (execState != "FINISHED") {
                anyFailed = true
            }
        }
        return if (anyFailed) 1 else 0
    }

    private inner class TokenProvider(
        private val explicitToken: String?,
        private val credentialsPath: String?,
    ) {
        val credentials: GoogleCredentials by lazy { loadCredentials() }

        val quotaProjectId: String?
            get() =
                if (!explicitToken.isNullOrBlank()) {
                    null
                } else {
                    credentials.quotaProjectId
                }

        fun getToken(forceRefresh: Boolean = false): String {
            if (forceRefresh) {
                credentials.refresh()
            } else {
                credentials.refreshIfExpired()
            }
            return credentials.accessToken.tokenValue
        }

        private fun loadCredentials(): GoogleCredentials {
            if (!explicitToken.isNullOrBlank()) {
                println("Using explicit access token")
                return GoogleCredentials.create(AccessToken(explicitToken.trim(), null))
            }
            val creds =
                credentialsPath
                    ?.takeIf { it.isNotBlank() && File(it).isFile }
                    ?.let { path ->
                        println("Using credentials file: $path")
                        File(path).inputStream().use { GoogleCredentials.fromStream(it) }
                    }
                    ?: run {
                        println("Using GoogleCredentials.getApplicationDefault()")
                        GoogleCredentials.getApplicationDefault()
                    }
            return if (creds.createScopedRequired()) {
                creds.createScoped(listOf(CLOUD_PLATFORM_SCOPE))
            } else {
                creds
            }
        }
    }

    private fun ensureGcsUri(
        pathOrGs: String,
        project: String,
        bucket: String,
        runPrefix: String,
        tokenProvider: TokenProvider,
    ): String {
        if (pathOrGs.startsWith("gs://")) return pathOrGs
        val file = File(pathOrGs)
        require(file.isFile) { "APK not found: $pathOrGs" }

        val objectName = if (runPrefix.isNotEmpty()) "$runPrefix/${file.name}" else file.name
        val storage =
            StorageOptions.newBuilder()
                .setProjectId(project)
                .setCredentials(tokenProvider.credentials)
                .build()
                .service
        val blobInfo =
            BlobInfo.newBuilder(BlobId.of(bucket, objectName))
                .setContentType("application/vnd.android.package-archive")
                .build()
        storage.createFrom(blobInfo, file.toPath())
        val gsPath = "gs://$bucket/$objectName"
        println("Uploaded $pathOrGs -> $gsPath")
        return gsPath
    }

    private fun httpJson(
        method: String,
        url: String,
        tokenProvider: TokenProvider,
        quotaProject: String,
        activeProxySelector: ProxySelector,
        body: String? = null,
    ): String {
        val bodyBytes = body?.toByteArray(StandardCharsets.UTF_8)
        fun execute(forceRefresh: Boolean): Pair<Int, String> {
            val headers = buildMap {
                put("Authorization", "Bearer ${tokenProvider.getToken(forceRefresh)}")
                put("Accept", "application/json")
                put("X-Goog-User-Project", quotaProject)
                if (bodyBytes != null) put("Content-Type", "application/json")
            }
            return sendBytes(
                method = method,
                url = url,
                headers = headers,
                proxySelector = activeProxySelector,
                body = bodyBytes,
            )
        }

        var (statusCode, responseBody) = execute(forceRefresh = false)
        if (statusCode == 401) {
            val refreshed = execute(forceRefresh = true)
            statusCode = refreshed.first
            responseBody = refreshed.second
        }
        if (statusCode !in 200..299) {
            throw HttpStatusException(method, url, statusCode, responseBody)
        }
        return responseBody
    }

    private fun sendBytes(
        method: String,
        url: String,
        headers: Map<String, String>,
        proxySelector: ProxySelector,
        body: ByteArray? = null,
    ): Pair<Int, String> {
        val uri = URI.create(url)
        val proxy = proxySelector.select(uri).firstOrNull() ?: Proxy.NO_PROXY
        val conn =
            (uri.toURL().openConnection(proxy) as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 30_000
                readTimeout = 60_000
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (body != null) {
                    doOutput = true
                    setFixedLengthStreamingMode(body.size)
                }
            }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            code to text
        } catch (e: IOException) {
            if (e is UnknownHostException || e is java.net.ConnectException) {
                return sendViaCurl(method, url, headers, body, e)
            }
            throw HttpTransportException(
                "HTTP $method $url failed: ${e::class.java.simpleName}: ${e.message}",
                e,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun sendViaCurl(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        originalError: Exception,
    ): Pair<Int, String> {
        val hasBody = body != null
        val headerConfig =
            headers.entries.joinToString("\n") { (k, v) ->
                val escaped = v.replace("\\", "\\\\").replace("\"", "\\\"")
                """header = "$k: $escaped""""
            }
        var tempConfigFile: File? = null
        try {
            val configArg =
                if (hasBody) {
                    val attrs =
                        PosixFilePermissions.asFileAttribute(
                            PosixFilePermissions.fromString("rw-------")
                        )
                    Files.createTempFile("ftl-curl-", ".cfg", attrs)
                        .toFile()
                        .apply {
                            writeText(headerConfig)
                            tempConfigFile = this
                        }
                        .absolutePath
                } else {
                    "-"
                }
            val cmd = buildList {
                add("curl")
                add("-sS")
                add("-X")
                add(method)
                add("-K")
                add(configArg)
                if (hasBody) {
                    add("--data-binary")
                    add("@-")
                }
                add("-w")
                add("\n%{http_code}")
                add(url)
            }
            val process =
                try {
                    ProcessBuilder(cmd).redirectErrorStream(false).start()
                } catch (curlErr: Exception) {
                    throw HttpTransportException(
                        "HTTP $method $url failed (${originalError::class.java.simpleName}: " +
                            "${originalError.message}) and curl fallback could not start: " +
                            "${curlErr.message}",
                        originalError,
                    )
                }
            if (body != null) {
                process.outputStream.use { it.write(body) }
            } else {
                process.outputStream.use {
                    it.write(headerConfig.toByteArray(StandardCharsets.UTF_8))
                }
            }
            val stdout = process.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
            val stderr =
                process.errorStream.bufferedReader(StandardCharsets.UTF_8).readText().trim()
            val exitCode = process.waitFor()
            if (exitCode != 0) {
                throw HttpTransportException(
                    "HTTP $method $url failed (${originalError::class.java.simpleName}: " +
                        "${originalError.message}); curl fallback also failed (exit $exitCode): $stderr",
                    originalError,
                )
            }
            val lastNewline = stdout.lastIndexOf('\n')
            val codeStr =
                if (lastNewline >= 0) stdout.substring(lastNewline + 1).trim() else stdout.trim()
            val respBody = if (lastNewline >= 0) stdout.substring(0, lastNewline) else ""
            val code =
                codeStr.toIntOrNull()
                    ?: throw HttpTransportException(
                        "Unexpected curl status output '$codeStr' for $method $url",
                        originalError,
                    )
            return code to respBody
        } finally {
            tempConfigFile?.delete()
        }
    }

    private fun pollMatrix(
        project: String,
        matrixId: String,
        tokenProvider: TokenProvider,
        quotaProject: String,
        activeProxySelector: ProxySelector,
        intervalSeconds: Long,
        maxPollDurationMs: Long,
    ): TestMatrixResponse {
        val url =
            "$TESTING_API_BASE/projects/${urlEncode(project)}/testMatrices/${urlEncode(matrixId)}"
        val deadline = System.currentTimeMillis() + maxPollDurationMs
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        var lastState: String? = null
        var consecutiveErrors = 0
        try {
            while (true) {
                try {
                    val matrix =
                        GSON.fromJson(
                            httpJson("GET", url, tokenProvider, quotaProject, activeProxySelector),
                            TestMatrixResponse::class.java,
                        )
                    consecutiveErrors = 0
                    val state = matrix.state ?: "TEST_STATE_UNSPECIFIED"
                    if (state != lastState) {
                        println("Matrix $matrixId state: $state")
                        lastState = state
                    }
                    if (state in TERMINAL_STATES) {
                        return matrix
                    }
                } catch (e: HttpStatusException) {
                    val retryable = e.statusCode == 429 || e.statusCode in 500..599
                    if (!retryable || ++consecutiveErrors > 5) throw e
                    val backoffMs = minOf(30_000L, 2_000L shl (consecutiveErrors - 1))
                    System.err.println(
                        "Transient HTTP ${e.statusCode} polling $matrixId " +
                            "(attempt $consecutiveErrors/5); retrying in ${backoffMs}ms"
                    )
                    scheduler.schedule({}, backoffMs, TimeUnit.MILLISECONDS).get()
                    continue
                } catch (e: HttpTransportException) {
                    if (++consecutiveErrors > 5) throw e
                    val backoffMs = minOf(30_000L, 2_000L shl (consecutiveErrors - 1))
                    System.err.println(
                        "Transient error polling $matrixId (${e.message}) " +
                            "(attempt $consecutiveErrors/5); retrying in ${backoffMs}ms"
                    )
                    scheduler.schedule({}, backoffMs, TimeUnit.MILLISECONDS).get()
                    continue
                }

                if (System.currentTimeMillis() >= deadline) {
                    error(
                        "Timed out waiting for TestMatrix $matrixId after " +
                            "${maxPollDurationMs / 1000}s"
                    )
                }
                scheduler.schedule({}, intervalSeconds * 1000, TimeUnit.MILLISECONDS).get()
            }
        } finally {
            scheduler.shutdownNow()
        }
    }
}

private class HttpStatusException(
    method: String,
    url: String,
    val statusCode: Int,
    body: String,
) : RuntimeException("$method $url failed ($statusCode): $body")

private class HttpTransportException(
    message: String,
    cause: Throwable,
) : RuntimeException(message, cause)

private fun resolveProxySelector(proxyUrl: String?): ProxySelector {
    val proxyEnv = proxyUrl?.takeIf(String::isNotBlank) ?: return ProxySelector.getDefault()
    val normalized = if ("://" in proxyEnv) proxyEnv else "http://$proxyEnv"
    val uri = URI.create(normalized)
    val host = uri.host ?: return ProxySelector.getDefault()
    val port = if (uri.port > 0) uri.port else 80
    val proxyType =
        when (uri.scheme?.lowercase()) {
            "socks",
            "socks4",
            "socks5",
            "socks5h" -> Proxy.Type.SOCKS
            else -> Proxy.Type.HTTP
        }
    val proxy = Proxy(proxyType, InetSocketAddress(host, port))
    return object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = listOf(proxy)

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
    }
}

private fun parseGsUri(gsUri: String): Pair<String, String> {
    require(gsUri.startsWith("gs://")) { "Expected gs:// URI, got: $gsUri" }
    val withoutScheme = gsUri.removePrefix("gs://")
    val slashIdx = withoutScheme.indexOf('/')
    return if (slashIdx == -1) {
        withoutScheme to ""
    } else {
        withoutScheme.substring(0, slashIdx) to withoutScheme.substring(slashIdx + 1).trim('/')
    }
}

private fun parseDevice(spec: String): Map<String, String> {
    val device =
        mutableMapOf(
            "androidModelId" to "MediumPhone.arm",
            "androidVersionId" to "37",
            "locale" to "en",
            "orientation" to "portrait",
        )
    val keyMap =
        mapOf(
            "model" to "androidModelId",
            "version" to "androidVersionId",
            "locale" to "locale",
            "orientation" to "orientation",
        )
    for (item in spec.split(",")) {
        val eqIdx = item.indexOf('=')
        require(eqIdx > 0) { "Invalid --device entry '$item', expected key=value" }
        val k = item.substring(0, eqIdx)
        val v = item.substring(eqIdx + 1)
        val mapped = keyMap[k] ?: error("Unknown device key '$k'. Valid: ${keyMap.keys}")
        device[mapped] = v
    }
    return device
}

private data class TestMatrixResponse(
    val testMatrixId: String? = null,
    val state: String? = null,
    val outcomeSummary: String? = null,
    val invalidMatrixDetails: String? = null,
    val resultStorage: ResultStorageResponse? = null,
    val testExecutions: List<TestExecutionResponse>? = null,
)

private data class ResultStorageResponse(val resultsUrl: String? = null)

private data class TestExecutionResponse(
    val state: String? = null,
    val testDetails: TestDetailsResponse? = null,
)

private data class TestDetailsResponse(val errorMessage: String? = null)

private fun buildTestMatrixJson(
    config: FtlRunConfig,
    appGcs: String?,
    testGcs: String,
    additionalGcs: List<String>,
    resultsGcs: String,
): String {
    val instrumentation =
        buildMap<String, Any> {
            put("testApk", mapOf("gcsPath" to testGcs))
            put("instrumentInPrivateComputeCore", config.instrumentInPrivateComputeCore)
            if (appGcs != null) put("appApk", mapOf("gcsPath" to appGcs))
            if (config.testTargets.isNotEmpty()) put("testTargets", config.testTargets)
            if (config.testRunnerClass != null) put("testRunnerClass", config.testRunnerClass)
            if (config.shardCount != null) {
                put(
                    "shardingOption",
                    mapOf("uniformSharding" to mapOf("numShards" to config.shardCount)),
                )
            }
            when (config.useOrchestrator) {
                true -> put("orchestratorOption", "USE_ORCHESTRATOR")
                false -> put("orchestratorOption", "DO_NOT_USE_ORCHESTRATOR")
                null -> Unit
            }
        }

    val testSetup =
        buildMap<String, Any> {
            if (additionalGcs.isNotEmpty()) {
                put(
                    "additionalApks",
                    additionalGcs.map { mapOf("location" to mapOf("gcsPath" to it)) },
                )
            }
            val nonBlankEnvVars = config.envVars.filter { it.isNotBlank() }
            if (nonBlankEnvVars.isNotEmpty()) {
                put(
                    "environmentVariables",
                    nonBlankEnvVars.map { entry ->
                        val idx = entry.indexOf('=')
                        require(idx > 0) { "Invalid --env '$entry', expected KEY=VALUE" }
                        mapOf("key" to entry.substring(0, idx), "value" to entry.substring(idx + 1))
                    },
                )
            }
            if (config.directoriesToPull.isNotEmpty()) {
                put("directoriesToPull", config.directoriesToPull)
            }
        }

    val testSpec =
        buildMap<String, Any> {
            put("androidInstrumentationTest", instrumentation)
            put("testTimeout", normalizeTimeout(config.testTimeout))
            put("disablePerformanceMetrics", config.disablePerformanceMetrics)
            if (testSetup.isNotEmpty()) put("testSetup", testSetup)
        }

    val payload =
        mapOf(
            "clientInfo" to mapOf("name" to "FtlApiRunner.kt"),
            "testSpecification" to testSpec,
            "environmentMatrix" to
                mapOf(
                    "androidDeviceList" to
                        mapOf("androidDevices" to config.devices.map(::parseDevice))
                ),
            "resultStorage" to mapOf("googleCloudStorage" to mapOf("gcsPath" to resultsGcs)),
        )
    return GSON.toJson(payload)
}

private fun parseTimeoutMillis(raw: String): Long {
    val trimmed = raw.trim()
    val seconds =
        when {
            trimmed.endsWith("m") -> trimmed.dropLast(1).toLong() * 60
            trimmed.endsWith("h") -> trimmed.dropLast(1).toLong() * 3600
            trimmed.endsWith("s") -> trimmed.dropLast(1).toLong()
            else -> trimmed.toLong()
        }
    return seconds * 1000L
}

private fun normalizeTimeout(raw: String): String {
    val trimmed = raw.trim()
    return when {
        trimmed.endsWith("m") -> "${trimmed.dropLast(1).toLong() * 60}s"
        trimmed.endsWith("h") -> "${trimmed.dropLast(1).toLong() * 3600}s"
        trimmed.endsWith("s") -> trimmed
        else -> "${trimmed.toLong()}s"
    }
}

private fun urlEncode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)
