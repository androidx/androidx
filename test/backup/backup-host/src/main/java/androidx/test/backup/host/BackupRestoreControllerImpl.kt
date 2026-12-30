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

import androidx.test.backup.host.BackupActionWireProtocol.MAX_INLINE_COMMAND_BYTES
import com.android.adblib.AdbSession
import com.android.backup.BackupMetadata
import com.android.backup.BackupProgressListener
import com.android.backup.BackupResult
import com.android.backup.BackupService as Service
import com.android.backup.BackupType as ServiceType
import com.android.backup.ErrorCode
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.time.Duration
import java.util.Locale
import java.util.UUID
import java.util.logging.Logger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration as KotlinDuration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.toKotlinDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tracks the last Google Play services restore completion time per device serial so automatic
 * isolation on API levels 31 to 34 can wait out Google Play services' 10-second post-restore window
 * before running `pm clear`.
 */
internal class RestoreCredentialWindowTracker(
    private val window: KotlinDuration = DEFAULT_WINDOW,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val lastRestoreBySerial = HashMap<String, TimeMark>()

    fun recordRestoreCompleted(serialNumber: String) {
        synchronized(lastRestoreBySerial) {
            lastRestoreBySerial[serialNumber] = timeSource.markNow()
        }
    }

    fun remainingWindow(serialNumber: String): KotlinDuration =
        synchronized(lastRestoreBySerial) {
            val completedAt = lastRestoreBySerial[serialNumber] ?: return KotlinDuration.ZERO
            val remaining = window - completedAt.elapsedNow()
            if (remaining <= KotlinDuration.ZERO) {
                lastRestoreBySerial.remove(serialNumber)
                KotlinDuration.ZERO
            } else {
                remaining
            }
        }

    fun clear(serialNumber: String) {
        synchronized(lastRestoreBySerial) { lastRestoreBySerial.remove(serialNumber) }
    }

    companion object {
        /**
         * Google Play services retains restore credentials when `pm clear` arrives within 10 s of a
         * restore on API levels 31 to 34; a 500 ms buffer absorbs host/device clock skew.
         */
        val DEFAULT_WINDOW: KotlinDuration = 10_500.milliseconds
        const val MAX_AFFECTED_API_LEVEL: Int = 34
    }
}

private object RequiresAppDataKey : CoroutineContext.Key<RequiresAppData>

/**
 * Marks the coroutine of a flow whose storage domains are app data, so that its backup and restore
 * fail when they have only authentication data.
 */
private object RequiresAppData : AbstractCoroutineContextElement(RequiresAppDataKey)

/**
 * The [BackupRestoreController] of [applicationId] on the device [serialNumber].
 *
 * @param testApplicationId the package of the test APK whose runner runs device actions, or null to
 *   look the runner up on the device
 */
internal class BackupRestoreControllerImpl(
    private val adbSession: AdbSession,
    override val serialNumber: String,
    override val apiLevel: Int,
    override val applicationId: String,
    private val testApplicationId: String? = null,
    private val testedApks: List<Path> = emptyList(),
    private val telemetryPublisher: ((key: String, value: String) -> Unit)? = null,
    private val cleanupTimeout: KotlinDuration = DEFAULT_CLEANUP_TIMEOUT,
    backupServiceProvider: () -> Service = { createBackupService(adbSession) },
    private val defaultCommandTimeout: KotlinDuration = BackupDeviceShell.DEFAULT_COMMAND_TIMEOUT,
    private val restoreWindowTracker: RestoreCredentialWindowTracker =
        RestoreCredentialWindowTracker(),
) : BackupRestoreController {

    @Volatile
    internal var lastExecutionSummary: BackupExecutionSummary? = null
        private set

    @Volatile
    internal var lastRestoreCredentialLogLines: List<String> = emptyList()
        private set

    @Volatile
    internal var lastRestoreHadArchiveCredential: Boolean = false
        private set

    @Volatile internal var explicitRole: String = ""

    @Volatile internal var cachedDeviceFacts: DeviceFacts? = null

    /** Collects the code coverage of the app, or null if the test suite doesn't ask for it. */
    @Volatile internal var coverage: BackupCoverageCollector? = null

    /**
     * Whether the device library in the test APK predates the action that runs several storage
     * actions in one device run.
     */
    @Volatile private var lacksStorageBatch = false

    /**
     * Cached instrumentation runner component resolved via `pm list instrumentation`. Invalidated
     * when the app or test APK is installed or uninstalled, or if `am instrument` reports it
     * missing.
     */
    @Volatile private var cachedRunner: String? = null

    private val logger = Logger.getLogger(BackupRestoreControllerImpl::class.java.name)

    private val shell =
        BackupDeviceShell(
            adbSession,
            serialNumber,
            defaultCommandTimeout = defaultCommandTimeout,
        )

    internal val deviceShell: BackupDeviceShell
        get() = shell

    private val localTransport = BackupLocalTransport(shell, applicationId, cleanupTimeout)

    private val backupService: Service by lazy(backupServiceProvider)

    override suspend fun runBackupRestoreFlow(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
        resetMode: AppResetMode,
    ): BackupRestoreController =
        runBackupRestoreFlow(listOf(storage), outputDir, mode, restoreOn, resetMode)

    override suspend fun runBackupRestoreFlow(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
        resetMode: AppResetMode,
    ): BackupRestoreController {
        val tracker = BackupExecutionTracker(mode, storages.size)
        val capture = ActiveCaptureContext.current()
        capture?.captureFirstCallSiteIfNeeded()
        val requiresAppData = storages.any {
            it !is StorageDomain.CustomData && it !is StorageDomain.ExcludedData
        }
        val flowContext =
            (capture?.coroutineContext() ?: EmptyCoroutineContext) +
                if (requiresAppData) RequiresAppData else EmptyCoroutineContext
        return withContext(flowContext) {
            try {
                require(storages.isNotEmpty()) { "At least one StorageDomain must be provided." }
                require(storages.any { it !is StorageDomain.ExcludedData }) {
                    "All storages are ExcludedData, so the flow can't verify that the restore " +
                        "happened. Add a domain that the restore brings back."
                }
                require(restoreOn.applicationId == applicationId) {
                    "restoreOn applicationId (${restoreOn.applicationId}) must match this " +
                        "controller's applicationId ($applicationId)."
                }
                require(
                    mode != BackupTransportMode.LOCAL || restoreOn.serialNumber == serialNumber
                ) {
                    "A LOCAL backup stays in the local transport of $serialNumber, so " +
                        "${restoreOn.serialNumber} can't restore it. To restore on another device, use " +
                        "a cloud or device-to-device mode."
                }
                if (resetMode == AppResetMode.REINSTALL) {
                    require(mode != BackupTransportMode.LOCAL) {
                        "AppResetMode.REINSTALL can't be used with a LOCAL backup, because " +
                            "Android can restore a local backup as soon as the app is installed " +
                            "again. Use AppResetMode.CLEAR_DATA."
                    }
                    (restoreOn as? BackupRestoreControllerImpl)?.checkHasTestedApks()
                }

                if (capture != null) {
                    capture.recordStorages(storages)
                    capture.recordFlowEndpoints(mode, serialNumber, restoreOn.serialNumber)
                    if (restoreOn is BackupRestoreControllerImpl) {
                        capture.addParticipant(restoreOn)
                    }
                }
                if (mode != BackupTransportMode.LOCAL) {
                    (restoreOn as? BackupRestoreControllerImpl)?.requireGmsRestoreSupport()
                }

                val clearCallLabel =
                    if (resetMode == AppResetMode.REINSTALL) "reinstallApp()" else "clearAppData()"
                val stageSpecs =
                    listOf(
                        FlowStageSpec(
                            TestExecutionCapture.StepKind.SEED_ACTION,
                            "Setup",
                            this@BackupRestoreControllerImpl,
                            formatFlowDomainCall("Seed", storages),
                        ),
                        FlowStageSpec(
                            TestExecutionCapture.StepKind.BACKUP,
                            "Backup",
                            this@BackupRestoreControllerImpl,
                            "performBackup($mode)",
                        ),
                        FlowStageSpec(
                            TestExecutionCapture.StepKind.CLEAR_DATA,
                            "Clear",
                            restoreOn,
                            clearCallLabel,
                        ),
                        FlowStageSpec(
                            TestExecutionCapture.StepKind.RESTORE,
                            "Restore",
                            restoreOn,
                            "performRestore(backupFile)",
                        ),
                        FlowStageSpec(
                            TestExecutionCapture.StepKind.VERIFY_ACTION,
                            "Verify",
                            restoreOn,
                            formatFlowDomainCall("Verify", storages),
                        ),
                    )

                suspend fun <T> runStage(index: Int, block: suspend () -> T): T {
                    val spec = stageSpecs[index]
                    if (capture == null) {
                        return tracker.stage(spec.stage, block)
                    }
                    return capture.runStep(
                        isNumbered = true,
                        kind = spec.kind,
                        name = spec.name,
                        controller = spec.controller,
                        call = spec.call,
                        durationMillisOverride = { tracker.durationOf(spec.stage).toMillis() },
                        onStepFailed = {
                            for (skippedIdx in (index + 1) until stageSpecs.size) {
                                val skipped = stageSpecs[skippedIdx]
                                capture.addStep(
                                    isNumbered = true,
                                    kind = skipped.kind,
                                    name = skipped.name,
                                    controller = skipped.controller,
                                    call = skipped.call,
                                    durationMs = 0L,
                                    status = TestDetailRecord.STATUS_SKIPPED,
                                )
                            }
                        },
                    ) {
                        tracker.stage(spec.stage, block)
                    }
                }

                logger.info(
                    "Executing standard backup and restore flow for $applicationId across " +
                        "${storages.size} storage domains..."
                )
                val runs = BackupActionWireProtocol.deviceRuns(storages)
                val verifyCalls =
                    runStage(0) {
                        runs.map { domains ->
                            domains.forEach { logger.info("Seeding data on device for $it...") }
                            val data =
                                runStorageActions(
                                    domains,
                                    domains.map { BackupActionWireProtocol.populateCall(it) },
                                )
                            domains.zip(data, BackupActionWireProtocol::verifyCall)
                        }
                    }
                val backupFile =
                    runStage(1) {
                        capture?.markBackupStarted(serialNumber, mode)
                        logger.info("Performing backup via performBackup ($mode)...")
                        performBackup(mode, outputDir)
                    }
                recordBackupArchive(capture, mode, backupFile)
                runStage(2) {
                    if (resetMode == AppResetMode.REINSTALL) {
                        logger.info("Reinstalling app via reinstallApp...")
                        restoreOn.reinstallApp()
                    } else {
                        logger.info("Clearing app sandbox via clearAppData...")
                        restoreOn.clearAppData()
                    }
                }
                runStage(3) {
                    capture?.markRestoreStarted(restoreOn.serialNumber, mode)
                    logger.info("Restoring data via performRestore...")
                    restoreOn.performRestore(backupFile)
                }
                runStage(4) {
                    val restoreController = restoreOn as? BackupRestoreControllerImpl
                    val restoreCredentialLogs =
                        restoreController?.lastRestoreCredentialLogLines.orEmpty()
                    val shouldAttachCredentialLogs =
                        restoreCredentialLogs.isNotEmpty() &&
                            (restoreController?.lastRestoreHadArchiveCredential == true ||
                                storages.any {
                                    it is StorageDomain.CustomData ||
                                        (it is StorageDomain.ExcludedData &&
                                            it.domain is StorageDomain.CustomData)
                                } ||
                                hasRestoreCredentialFailureLine(restoreCredentialLogs))
                    try {
                        runs.zip(verifyCalls).forEach { (domains, calls) ->
                            domains.forEach {
                                logger.info("Verifying restored data on device for $it...")
                            }
                            restoreOn.runStorageActions(domains, calls)
                        }
                    } catch (e: IOException) {
                        if (!shouldAttachCredentialLogs) throw e
                        val enrichedMessage =
                            appendRestoreCredentialLogs(e.message.orEmpty(), restoreCredentialLogs)
                        val wrapped =
                            if (e is BackupRestoreException) {
                                BackupRestoreException(e.errorCode, enrichedMessage, e.cause)
                            } else {
                                IOException(enrichedMessage, e.cause)
                            }
                        wrapped.stackTrace = e.stackTrace
                        e.suppressed.forEach(wrapped::addSuppressed)
                        throw wrapped
                    }
                }
            } catch (e: Exception) {
                // A cancelled flow has no outcome to report. A CancellationException thrown while
                // the flow is still active, such as the timeout of an inner withTimeout, is a
                // failure.
                if (e !is CancellationException || currentCoroutineContext().isActive) {
                    record(tracker.failed(e), capture)
                }
                throw e
            }
            val summary = tracker.succeeded()
            record(summary, capture)
            logger.info(
                "Standard backup and restore flow executed successfully across all storage " +
                    "domains with 100% data integrity! (${summary.totalDuration.toMillis()}ms)"
            )
            this@BackupRestoreControllerImpl
        }
    }

    /**
     * Runs [calls], the device action calls of [domains] in the same order, and throws if an action
     * fails. Returns the data of each action, which is empty for actions that ran in a batch.
     */
    /*
     * NOTE: Several calls are calls of the built-in storage actions, whose data nothing reads. They
     * run in one device run, as one call of the batch action, which names the call that failed.
     *
     * A batch that fails without naming a call says nothing about its calls: the device library
     * predates the batch action, or the run timed out or crashed. Its calls then run one by one,
     * so that the call that fails reports its own failure. A controller of another implementation
     * always runs them one by one.
     */
    private suspend fun BackupRestoreController.runStorageActions(
        domains: List<StorageDomain>,
        calls: List<Pair<String, Map<String, String>>>,
    ): List<Map<String, String>> {
        val controller = this as? BackupRestoreControllerImpl
        if (calls.size > 1 && controller != null && !controller.lacksStorageBatch) {
            val (batchAction, batchArgs) = BackupActionWireProtocol.storageBatchCall(calls)
            val result = runOnDevice(batchAction, batchArgs)
            if (result !is BackupActionResult.Failure) return calls.map { emptyMap() }
            val failedCall = BackupActionWireProtocol.failedBatchCall(result)
            if (failedCall != null && failedCall in calls.indices) {
                throw storageActionFailure(domains[failedCall], calls[failedCall].first, result)
            }
            if (BackupActionWireProtocol.isStorageBatchMissing(result)) {
                controller.lacksStorageBatch = true
                logger.info(
                    "The test APK on ${controller.serialNumber} has a version of " +
                        "androidx.test.backup:backup that can't run several storage actions in " +
                        "one device run, so they run one by one. Update it to the version of " +
                        "androidx.test.backup:backup-host to seed and verify storage domains " +
                        "faster."
                )
            } else {
                logger.info(
                    "Running ${calls.size} storage actions on ${controller.serialNumber} one by " +
                        "one, because running them in one device run failed: " +
                        result.errorMessage
                )
            }
        }
        return domains.zip(calls) { domain, (actionClassName, args) ->
            val result = runOnDevice(actionClassName, args)
            if (result is BackupActionResult.Failure) {
                throw storageActionFailure(domain, actionClassName, result)
            }
            result.data
        }
    }

    /**
     * Returns the failure of the flow for [failure] of the action [actionClassName] of [domain].
     */
    private fun storageActionFailure(
        domain: StorageDomain,
        actionClassName: String,
        failure: BackupActionResult.Failure,
    ): IOException {
        val summary =
            "${actionClassName.substringAfterLast('.')} failed for $domain: ${failure.errorMessage}"
        val trace = failure.stackTrace?.takeIf { it.isNotBlank() }
        return IOException(if (trace == null) summary else "$summary\n$trace")
    }

    /** Stores [summary] as the latest one and publishes it; publishing never fails the flow. */
    private fun record(summary: BackupExecutionSummary, capture: TestExecutionCapture? = null) {
        lastExecutionSummary = summary
        (capture ?: ActiveCaptureContext.current())?.publishedFlowTelemetry = true
        val publisher = telemetryPublisher ?: return
        try {
            summary.publishTo(publisher)
        } catch (e: Throwable) {
            logger.warning("Failed to publish telemetry: ${e.message}")
        }
    }

    /** Publishes one telemetry entry; publishing never fails backup or restore operations. */
    private fun publishTelemetry(key: String, value: String) {
        val publisher = telemetryPublisher ?: return
        try {
            publisher(key, value)
        } catch (e: Throwable) {
            logger.warning("Failed to publish telemetry ($key): ${e.message}")
        }
    }

    /**
     * Returns the result of [block], or null when it does not complete within [timeout].
     *
     * On timeout, force-stops the app, so that nothing [block] started keeps running on the device.
     * Cancellation of the caller is propagated, not reported as a timeout.
     */
    private suspend fun <T : Any> withinTimeout(timeout: Duration, block: suspend () -> T): T? {
        require(!timeout.isNegative && !timeout.isZero) { "Timeout must be positive: $timeout" }
        // The kotlin.time overload rounds a sub-millisecond remainder up instead of truncating it.
        val result = withTimeoutOrNull(timeout.toKotlinDuration()) { block() }
        if (result == null) {
            logger.warning(
                "Timed out after ${timeout.toKotlinDuration()}; force-stopping $applicationId."
            )
            try {
                withTimeoutOrNull(cleanupTimeout) { shell.forceStop(applicationId) }
                    ?: logger.warning("Force-stopping $applicationId did not complete.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("Failed to force-stop $applicationId: ${e.message}")
            }
        }
        return result
    }

    override suspend fun runOnDevice(
        actionClassName: String,
        args: Map<String, String>,
        timeout: Duration,
        waitForDebugger: Boolean,
    ): BackupActionResult =
        recordControllerCall(
            kindProvider = {
                when {
                    !it.hasSeenBackup -> TestExecutionCapture.StepKind.SEED_ACTION
                    it.hasSeenRestore -> TestExecutionCapture.StepKind.VERIFY_ACTION
                    else -> TestExecutionCapture.StepKind.OTHER
                }
            },
            stepNameProvider = { it.deriveStepPhase(isClearLike = false) },
            callLabel = formatRunOnDeviceCall(actionClassName),
            actionClassName = actionClassName,
            beforeRun = { it.recordActionArgs(args) },
            actionFailureExtractor = { (it as? BackupActionResult.Failure)?.errorMessage },
        ) {
            coverage?.beforeStart()
            val result =
                withinTimeout(timeout) {
                    runAction(
                        actionClassName,
                        args,
                        waitForDebugger,
                        timeout.toKotlinDuration() + INSTRUMENT_TIMEOUT_HEADROOM,
                    )
                } ?: BackupActionResult.Failure("Timed out after ${timeout.toKotlinDuration()}")
            if (result is BackupActionResult.Success) coverage?.afterAction()
            result
        }

    /*
     * NOTE: The device can start the runner later than the host asks for it, even after the host
     * has given up on the call, and it then runs in whatever process of the app starts next. So
     * the call has a run token: the host keeps it in a device file only while it waits for the
     * call, and the runner executes the action only if it finds its own token there.
     *
     * When the device reports that the process of the runner did not come up, the action did not
     * run, so the host runs it once more. A crash of that process is not such a report: the action
     * can have run before it.
     */
    private suspend fun runAction(
        actionClassName: String,
        args: Map<String, String>,
        waitForDebugger: Boolean,
        commandTimeout: KotlinDuration,
    ): BackupActionResult {
        val runToken = BackupActionWireProtocol.newRunToken()
        val instrumentationArgs =
            BackupActionWireProtocol.instrumentationArgs(
                actionClassName,
                args,
                waitForDebugger,
                runToken,
            )
        val cached = cachedRunner
        val usedCache = cached != null
        var activeRunner =
            cached
                ?: run {
                    val runners = installedRunners()
                    val found =
                        findRunner(runners)
                            ?: return BackupActionResult.Failure(noRunnerMessage(runners))
                    if (found in runners) cachedRunner = found
                    found
                }
        suspend fun instrument(runner: String): BackupRunnerReport {
            val command = BackupDeviceShell.instrumentCommand(runner, instrumentationArgs)
            return BackupRunnerReport.parse(
                if (command.toByteArray(Charsets.UTF_8).size <= MAX_INLINE_COMMAND_BYTES) {
                    shell.instrument(runner, instrumentationArgs, commandTimeout)
                } else {
                    instrumentWithArgsFile(
                        runner,
                        actionClassName,
                        args,
                        waitForDebugger,
                        runToken,
                        commandTimeout,
                    )
                }
            )
        }
        val runTokenFile = BackupActionWireProtocol.runTokenFilePath(applicationId)
        val report =
            withCleanup(cleanup = { shell.removeFile(runTokenFile) }, cleanupTimeout) {
                shell.writeLine(runTokenFile, runToken)
                var result = instrument(activeRunner)
                if (usedCache && result.runnerMissing) {
                    cachedRunner = null
                    logger.info(
                        "Cached instrumentation runner $activeRunner on $serialNumber was not " +
                            "found; refreshing runner lookup."
                    )
                    val runners = installedRunners()
                    val refreshed =
                        findRunner(runners)
                            ?: return@withCleanup BackupRunnerReport(
                                runnerFailure =
                                    BackupActionResult.Failure(noRunnerMessage(runners)),
                                inlinePayload = null,
                                payloadPath = null,
                            )
                    if (refreshed in runners) {
                        cachedRunner = refreshed
                        activeRunner = refreshed
                        result = instrument(activeRunner)
                    }
                }
                if (result.neverStarted) {
                    logger.warning(
                        "The process of $applicationId on $serialNumber was gone before " +
                            "$actionClassName could run in it; running the action again."
                    )
                    instrument(activeRunner)
                } else {
                    result
                }
            }
        val payloadPath = report.payloadPath
        val payloadJson =
            when {
                payloadPath != null ->
                    try {
                        pullOverflowPayload(payloadPath)
                    } catch (e: Exception) {
                        return BackupActionResult.Failure(
                            "Failed to pull Binder overflow payload: " + e.message
                        )
                    }
                // A failure with no payload is a crash or a runner error; nothing more to read. A
                // failure that does carry a payload is an action reporting its own failure, and the
                // payload is still read: it names the specific error, and an overflow file must not
                // be left behind.
                report.inlinePayload == null && report.runnerFailure != null ->
                    return report.runnerFailure
                else ->
                    report.inlinePayload.orEmpty().also {
                        logger.info("Executed $actionClassName on device.")
                        if (it.isNotEmpty()) logger.fine("Payload returned: $it")
                    }
            }
        return report.resultFor(payloadJson, actionClassName)
    }

    /**
     * Runs [actionClassName] with the instrumentation [runner], passing it [args] in a file that is
     * pushed to the device and deleted afterwards, and returns what the instrumentation printed.
     * [runToken] is the run token of the call.
     */
    private suspend fun instrumentWithArgsFile(
        runner: String,
        actionClassName: String,
        args: Map<String, String>,
        waitForDebugger: Boolean,
        runToken: String,
        commandTimeout: KotlinDuration,
    ): String {
        val argsFile = BackupActionWireProtocol.newArgsFilePath()
        val hostFile = Files.createTempFile("backup_args_", ".json")
        try {
            Files.write(hostFile, BackupActionWireProtocol.encodeArgsFile(args).toByteArray())
            return withCleanup(cleanup = { shell.removeFile(argsFile) }, cleanupTimeout) {
                logger.info("Pushing the arguments of $actionClassName to $argsFile...")
                shell.pushFile(hostFile, argsFile, BackupDeviceShell.SHELL_ONLY_FILE_MODE)
                shell.instrument(
                    runner,
                    BackupActionWireProtocol.argsFileInstrumentationArgs(
                        actionClassName,
                        argsFile,
                        waitForDebugger,
                        runToken,
                    ),
                    commandTimeout,
                )
            }
        } finally {
            Files.deleteIfExists(hostFile)
        }
    }

    /**
     * Reads the payload that a runner of an older version wrote to [devicePath], then deletes it.
     */
    private suspend fun pullOverflowPayload(devicePath: String): String {
        val localFile = File.createTempFile("overflow_", ".json")
        try {
            shell.pullFile(devicePath, localFile.toPath())
            shell.removeFile(devicePath)
            return BackupRunnerReport.parseOverflowFile(localFile.readText())
        } finally {
            localFile.delete()
        }
    }

    /** Returns the instrumentation components of the runners installed for the app. */
    private suspend fun installedRunners(): List<String> =
        shell.listInstrumentations(applicationId).filter {
            it.substringAfter('/') == BackupActionWireProtocol.RUNNER_CLASS
        }

    /**
     * Returns the instrumentation component of the runner among [runners], the runners installed
     * for the app: the one of [testApplicationId] when it is set, or null if it isn't among them,
     * or else the only runner, or else the one AGP gives the test APK.
     *
     * Without any installed runner, `am instrument` then reports that the test APK is missing.
     */
    private fun findRunner(runners: List<String>): String? {
        testApplicationId?.let {
            return "$it/${BackupActionWireProtocol.RUNNER_CLASS}"
                .takeIf { runner -> runner in runners }
        }
        val defaultRunner = BackupActionWireProtocol.runnerComponent(applicationId)
        if (runners.size > 1 && defaultRunner !in runners) {
            logger.warning("Several test APKs have a runner for $applicationId: $runners")
        }
        return runners.singleOrNull() ?: defaultRunner
    }

    /**
     * Returns why [testApplicationId] can't run device actions, naming the test APKs of [runners].
     */
    private fun noRunnerMessage(runners: List<String>): String {
        val testApks = runners.map { it.substringBefore('/') }.ifEmpty { listOf("none") }
        return "Test APK $testApplicationId isn't installed or has no " +
            "${BackupActionWireProtocol.RUNNER_CLASS} for $applicationId. Test APKs with one: " +
            testApks.joinToString()
    }

    override suspend fun performBackup(
        mode: BackupTransportMode,
        outputDir: Path,
        timeout: Duration,
    ): Path =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.BACKUP },
            stepNameProvider = { "Backup" },
            callLabel = "performBackup($mode)",
            beforeRun = { it.markBackupStarted(serialNumber, mode) },
            afterStepRecorded = { cap, path -> recordBackupArchive(cap, mode, path) },
        ) {
            coverage?.beforeStart()
            withinTimeout(timeout) {
                // Give `bmgr backupnow` headroom so withinTimeout enforces the deadline and stops
                // the app without racing the inner shell timeout.
                backup(mode, outputDir, timeout.toKotlinDuration() + INSTRUMENT_TIMEOUT_HEADROOM)
            } ?: throw IOException("Backup ($mode) timed out after ${timeout.toKotlinDuration()}")
        }

    private suspend fun backup(
        mode: BackupTransportMode,
        outputDir: Path,
        commandTimeout: KotlinDuration,
    ): Path {
        if (mode == BackupTransportMode.LOCAL) {
            val archive = prepareBackupFile(outputDir, mode)
            localTransport.backup(archive, commandTimeout)
            return archive.toPath()
        }
        val serviceType =
            when (mode) {
                BackupTransportMode.DEVICE_TO_DEVICE -> ServiceType.DEVICE_TO_DEVICE
                BackupTransportMode.CLOUD_ENCRYPTED -> ServiceType.CLOUD
                BackupTransportMode.CLOUD_UNENCRYPTED -> ServiceType.CLOUD_UNENCRYPTED
                else -> throw IllegalArgumentException("Unsupported backup transport mode: $mode")
            }
        val backupFile = prepareBackupFile(outputDir, mode)
        shell.unstopPackage(applicationId)

        logger.info(
            "Attempting full-fidelity production backup via BackupService for type $mode..."
        )
        val result =
            runBackupServiceWithRecovery(
                operation = "Backup ($mode)",
                onRetry = { backupFile.delete() },
            ) {
                backupService.backup(
                    serialNumber = serialNumber,
                    applicationId = applicationId,
                    type = serviceType,
                    backupFile = backupFile.toPath(),
                    listener = progressListener("Backup"),
                )
            }
        when (result) {
            is BackupResult.Success -> {
                restrictArchivePermissions(backupFile.toPath())
                val removedAuthData =
                    mode == BackupTransportMode.CLOUD_UNENCRYPTED && clearAuthBackupData(backupFile)
                if (removedAuthData) {
                    restrictArchivePermissions(backupFile.toPath())
                }
                reportArchiveRestoreCredential(
                    backupFile,
                    mode,
                    strippedForCloudUnencrypted = removedAuthData,
                )
                logger.info(
                    "BackupService successfully created production backup archive: " +
                        backupFile.absolutePath
                )
                return backupFile.toPath()
            }
            // The app sets android:allowBackup="false". Android then backs it up only device to
            // device, and the archive has at most authentication data, which is not the app data
            // that the storage domains of a flow may need.
            is BackupResult.WithoutAppData -> {
                if (
                    mode == BackupTransportMode.DEVICE_TO_DEVICE &&
                        currentCoroutineContext()[RequiresAppDataKey] == null &&
                        hasAuthBackupData(backupFile)
                ) {
                    restrictArchivePermissions(backupFile.toPath())
                    reportArchiveRestoreCredential(
                        backupFile,
                        mode,
                        strippedForCloudUnencrypted = false,
                    )
                    logger.info(
                        "Backup ($mode) of $applicationId has only authentication data, because " +
                            "the app does not allow backups (android:allowBackup=\"false\")."
                    )
                    return backupFile.toPath()
                }
                backupFile.delete()
                throw IOException(
                    "Backup ($mode) of $applicationId contains no app data, because the app " +
                        "does not allow backups (android:allowBackup=\"false\")"
                )
            }
            is BackupResult.Error -> throw serviceFailure(result, BackupErrorCode.BACKUP_FAILED)
        }
    }

    /**
     * Logs and publishes the restore credential (`auth_backup`) byte count in [backupFile] for a
     * Google Play services backup in [mode].
     */
    private fun reportArchiveRestoreCredential(
        backupFile: File,
        mode: BackupTransportMode,
        strippedForCloudUnencrypted: Boolean,
    ) {
        val authBytes = tryAuthBackupByteSize(backupFile) ?: return
        when {
            strippedForCloudUnencrypted ->
                logger.info(
                    "Removed restore credential (${Service.AUTH_DATA_FILE}) from " +
                        "${backupFile.name}, which $mode backups don't include; archive holds " +
                        "no restore credential."
                )
            authBytes > 0L -> {
                logger.info(
                    "Archive ${backupFile.name} holds a restore credential " +
                        "(${Service.AUTH_DATA_FILE}, $authBytes bytes)."
                )
                if (mode == BackupTransportMode.CLOUD_ENCRYPTED) {
                    logger.info(CLOUD_RESTORE_CREDENTIAL_CAVEAT)
                }
            }
            else -> logger.info("Archive ${backupFile.name} holds no restore credential.")
        }
        publishTelemetry(BackupReportKeys.RESTORE_CREDENTIAL_BYTES, authBytes.toString())
        ActiveCaptureContext.current()?.recordRestoreCredentialBytes(authBytes)
    }

    private fun recordBackupArchive(
        capture: TestExecutionCapture?,
        mode: BackupTransportMode,
        backupFile: Path,
    ) {
        val active = capture ?: return
        if (mode == BackupTransportMode.LOCAL) {
            active.recordArchive(
                fileName = backupFile.fileName.toString(),
                summaryValues = mapOf("storage" to LOCAL_ARCHIVE_SUMMARY),
                rawSourceFile = null,
                includeRawCopy = false,
            )
        } else {
            val file = backupFile.toFile()
            active.recordArchive(
                fileName = file.name,
                summaryValues = inspectBackupArchive(file),
                rawSourceFile = backupFile,
                includeRawCopy = active.effectiveIncludeRawArchives,
            )
        }
    }

    override suspend fun performRestore(
        backupFile: Path,
        timeout: Duration,
    ): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.RESTORE },
            stepNameProvider = { "Restore" },
            callLabel = "performRestore(backupFile)",
        ) {
            coverage?.beforeStart()
            withinTimeout(timeout) {
                // Give `bmgr restore` headroom so withinTimeout enforces the deadline and stops the
                // app without racing the inner shell timeout.
                restore(backupFile, timeout.toKotlinDuration() + INSTRUMENT_TIMEOUT_HEADROOM)
            }
                ?: throw BackupRestoreException(
                    BackupErrorCode.RESTORE_POLL_TIMEOUT,
                    "Restore timed out after ${timeout.toKotlinDuration()}",
                )
            coverage?.afterRestore()
            this
        }

    private suspend fun restore(backupFile: Path, commandTimeout: KotlinDuration) {
        lastRestoreCredentialLogLines = emptyList()
        lastRestoreHadArchiveCredential = false
        val localBackup = BackupLocalTransport.localBackupOf(backupFile)
        if (localBackup != null) {
            localTransport.validateRestoreTarget(backupFile, localBackup)
            val activeCapture = ActiveCaptureContext.current()
            activeCapture?.markRestoreStarted(serialNumber, BackupTransportMode.LOCAL)
            val restoreStart = deviceTimeOrNull()
            try {
                localTransport.restore(backupFile, localBackup, commandTimeout)
            } catch (e: BackupRestoreException) {
                if (e.errorCode == BackupErrorCode.RESTORE_FAILED) {
                    val skipReason =
                        restoreStart
                            ?.let { readLogcatOrNull(it) }
                            ?.let { restoreSkipReason(it, applicationId) }
                    if (skipReason != null) {
                        throw BackupRestoreException(
                            e.errorCode,
                            "Restore of $applicationId from ${backupFile.fileName} restored no app " +
                                "data: $skipReason",
                            e,
                        )
                    }
                }
                throw e
            }
            restoreStart?.let { checkRestoreNotSkipped(backupFile, it, isLocal = true) }
            activeCapture?.markRestoreCompleted()
            return
        }
        val metadata = readArchiveMetadata(backupFile)
        val detectedMode = metadata?.backupType?.toTransportMode()
        if (metadata != null && metadata.applicationId != applicationId) {
            throw IOException(
                "${backupFile.fileName} is a $detectedMode backup of ${metadata.applicationId}, " +
                    "not of $applicationId"
            )
        }
        val activeCapture = ActiveCaptureContext.current()
        if (activeCapture != null) {
            activeCapture.markRestoreStarted(
                serialNumber,
                if (!activeCapture.hasOwnTransportMode) detectedMode else null,
            )
        }
        requireGmsRestoreSupport()
        // Moves any foreground activity to the background so the restore agent can bind.
        shell.pressHome()
        var restoreStart = deviceTimeOrNull()

        logger.info(
            "Attempting full-fidelity production restore via BackupService for file: " +
                "${backupFile.toAbsolutePath()}..."
        )
        val result =
            runBackupServiceWithRecovery(
                operation = "Restore",
                onRetry = { restoreStart = deviceTimeOrNull() },
            ) {
                backupService.restore(
                    serialNumber = serialNumber,
                    backupFile = backupFile,
                    listener = progressListener("Restore"),
                )
            }
        val start = restoreStart
        when (result) {
            is BackupResult.Success -> {
                if (apiLevel <= RestoreCredentialWindowTracker.MAX_AFFECTED_API_LEVEL) {
                    restoreWindowTracker.recordRestoreCompleted(serialNumber)
                }
                start?.let {
                    checkRestoreNotSkipped(
                        backupFile,
                        it,
                        isLocal = false,
                        detectedMode = detectedMode,
                    )
                }
                activeCapture?.markRestoreCompleted()
                logger.info("BackupService successfully executed production restore.")
            }
            // Only a backup has this result.
            is BackupResult.WithoutAppData -> {
                val credentialLines = start?.let { readRestoreCredentialLogs(it) }.orEmpty()
                lastRestoreCredentialLogLines = credentialLines
                throw IOException(
                    appendRestoreCredentialLogs(
                        "Restore of $applicationId from ${backupFile.fileName} restored no app data",
                        credentialLines,
                    )
                )
            }
            is BackupResult.Error -> {
                val failure = serviceFailure(result, BackupErrorCode.RESTORE_FAILED)
                if (failure is BackupRestoreException && start != null) {
                    val credentialLines = readRestoreCredentialLogs(start)
                    if (credentialLines.isNotEmpty()) {
                        lastRestoreCredentialLogLines = credentialLines
                        throw BackupRestoreException(
                            failure.errorCode,
                            appendRestoreCredentialLogs(
                                failure.message.orEmpty(),
                                credentialLines,
                            ),
                            failure.cause,
                        )
                    }
                }
                throw failure
            }
        }
    }

    /**
     * Snapshots `backup_testing_flows_type`, runs [call] (retrying once on a testing-flow
     * `Permission Denial`), and restores `backup_testing_flows_type` in [NonCancellable] when
     * [call] returns, fails, times out, or is cancelled. `backup-restore` restores `bmgr`,
     * transport, and `backup_enable_testing_flows` itself.
     */
    private suspend fun runBackupServiceWithRecovery(
        operation: String,
        onRetry: suspend () -> Unit = {},
        call: suspend () -> BackupResult,
    ): BackupResult {
        val testingFlowsType = shell.readTestingFlowsType()
        suspend fun invoke(): BackupResult {
            val result = call()
            if (result is BackupResult.Error && result.throwable is CancellationException) {
                throw result.throwable
            }
            return result
        }
        return try {
            val first = invoke()
            if (first is BackupResult.Error && isTestingFlowPermissionDenial(first)) {
                logger.warning(
                    "$operation on $serialNumber hit a Google Play services testing-flow " +
                        "Permission Denial; retrying once."
                )
                onRetry()
                invoke()
            } else {
                first
            }
        } finally {
            if (testingFlowsType != null) {
                withContext(NonCancellable) {
                    try {
                        withTimeoutOrNull(cleanupTimeout) {
                            shell.restoreTestingFlowsType(testingFlowsType)
                        }
                            ?: logger.warning(
                                "Restoring backup_testing_flows_type on $serialNumber did not " +
                                    "complete within $cleanupTimeout."
                            )
                    } catch (restoreError: Exception) {
                        logger.warning(
                            "Failed to restore backup_testing_flows_type on $serialNumber: " +
                                "${restoreError.message}"
                        )
                    }
                }
            }
        }
    }

    /** Returns the time since the epoch on the device clock, or null if it cannot be read. */
    private suspend fun deviceTimeOrNull(): Duration? =
        try {
            shell.timeSinceEpoch()
        } catch (e: IOException) {
            logger.warning("Failed to read the device clock: ${e.message}")
            null
        }

    /** Returns logcat entries since [start], or null if logcat cannot be read. */
    private suspend fun readLogcatOrNull(start: Duration): String? =
        try {
            shell.dumpLogcatSince(start)
        } catch (e: IOException) {
            logger.warning("Failed to read logcat to check the restore: ${e.message}")
            null
        }

    private suspend fun readRestoreCredentialLogs(start: Duration): List<String> =
        readLogcatOrNull(start)?.let { restoreCredentialLogLines(it, applicationId) }.orEmpty()

    /**
     * Throws if Google Play services on the device is too old to restore cloud and device-to-device
     * backups: on Android 16 QPR2 (API level 36.1) and higher, versions lower than 26.33.30 take
     * them for cross-platform restores, so the restore fails. A device without Google Play services
     * is left to the backup service, which reports it.
     */
    private suspend fun requireGmsRestoreSupport() {
        // Android 16 QPR2 (API 36.1) devices report `sdk_full` without `sdk_minor`; fall back to
        // `sdk_minor` only when `sdk_full` is absent or not `<major>` / `<major>.<minor>`.
        val isApi36Point1OrHigher =
            when {
                apiLevel > 36 -> true
                apiLevel < 36 -> false
                else -> {
                    val fromSdkFull =
                        shell
                            .getProperty("ro.build.version.sdk_full")
                            ?.split('.')
                            ?.takeIf { it.size <= 2 }
                            ?.let { parts ->
                                val major = parts[0].toIntOrNull() ?: return@let null
                                val minor =
                                    if (parts.size == 2) {
                                        parts[1].toIntOrNull() ?: return@let null
                                    } else {
                                        0
                                    }
                                if (major < 0 || minor < 0) null
                                else major > 36 || (major == 36 && minor > 0)
                            }
                    fromSdkFull
                        ?: ((shell.getProperty("ro.build.version.sdk_minor")?.toIntOrNull() ?: 0) >
                            0)
                }
            }
        if (!isApi36Point1OrHigher) return
        val versionCode = shell.packageVersionCode("com.google.android.gms") ?: return
        if (versionCode >= MIN_GMS_VERSION_CODE_API_36_1) return
        val versionName = DeviceFactsReader.gmsVersionName(versionCode)
        throw BackupRestoreException(
            BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING,
            "Can't restore the backup on $serialNumber: Google Play services $versionName is too " +
                "old. On Android 16 QPR2 (API level 36.1) and higher, restoring cloud and " +
                "device-to-device backups requires Google Play services 26.33.30 or higher. " +
                "Update Google Play services through the Play Store on the device, or use a " +
                "system image that comes with a newer version",
        )
    }

    /**
     * Throws if Android or Google Play services logged since [start] that it skipped the restore of
     * the app.
     *
     * Both `bmgr` and Google Play services report a restore that skipped the app as successful, so
     * only logcat tells. When logcat cannot be read, the restore is taken as successful.
     *
     * @throws IOException that tells why the app was skipped
     */
    private suspend fun checkRestoreNotSkipped(
        backupFile: Path,
        start: Duration,
        isLocal: Boolean = false,
        detectedMode: BackupTransportMode? = null,
    ) {
        val logcat = readLogcatOrNull(start) ?: return
        if (isLocal) {
            val reason = restoreSkipReason(logcat, applicationId) ?: return
            throw IOException(
                "Restore of $applicationId from ${backupFile.fileName} restored no app data: " +
                    reason
            )
        }
        val credentialLines = restoreCredentialLogLines(logcat, applicationId)
        lastRestoreCredentialLogLines = credentialLines
        val archiveAuthBytes = tryAuthBackupByteSize(backupFile.toFile())
        val hasArchiveKey = (archiveAuthBytes ?: 0L) > 0L
        lastRestoreHadArchiveCredential = hasArchiveKey
        val authRestored = restoredAuthData(logcat, applicationId) && hasArchiveKey
        if (authRestored) {
            logger.info(
                "Google Play services restored a restore credential (${Service.AUTH_DATA_FILE}) " +
                    "for $applicationId."
            )
        } else if (hasArchiveKey) {
            logger.info(
                "Google Play services did not restore the restore credential " +
                    "(${Service.AUTH_DATA_FILE}, $archiveAuthBytes bytes) for $applicationId."
            )
        } else {
            logger.info("No restore credential was restored for $applicationId.")
        }
        if (
            hasArchiveKey &&
                detectedMode == BackupTransportMode.CLOUD_ENCRYPTED &&
                ActiveCaptureContext.current()?.hasSeenBackup != true
        ) {
            logger.info(CLOUD_RESTORE_CREDENTIAL_CAVEAT)
        }
        publishTelemetry(BackupReportKeys.RESTORE_CREDENTIAL_RESTORED, authRestored.toString())
        ActiveCaptureContext.current()?.recordRestoreCredentialRestored(authRestored)
        val reason = restoreSkipReason(logcat, applicationId) ?: return
        val tolerated =
            authRestored &&
                currentCoroutineContext()[RequiresAppDataKey] == null &&
                restoreSkipReason(logcat, applicationId, authDataRestored = true) == null
        if (tolerated) {
            logger.info("$reason. Only its authentication data was restored.")
            return
        }
        throw IOException(
            appendRestoreCredentialLogs(
                "Restore of $applicationId from ${backupFile.fileName} restored no app data: " +
                    reason,
                credentialLines,
            )
        )
    }

    override suspend fun fetchDeviceLogs(
        destinationPath: Path,
        duration: Duration,
    ): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.OTHER },
            stepNameProvider = { it.deriveStepPhase(isClearLike = false) },
            callLabel = "fetchDeviceLogs(\"${destinationPath.fileName}\")",
        ) {
            Files.write(destinationPath, shell.dumpLogcat(duration).toByteArray(Charsets.UTF_8))
            this
        }

    /**
     * Writes device logcat within [duration] to [destinationPath], capped at [maxBytes] UTF-8
     * bytes.
     *
     * Returns whether the logcat output was truncated.
     */
    internal suspend fun saveBoundedDeviceLogs(
        destinationPath: Path,
        duration: Duration,
        maxBytes: Int,
    ): Boolean {
        val raw = shell.dumpLogcat(duration)
        val bounded = capUtf8TailBounded(raw, maxBytes)
        Files.write(destinationPath, bounded.bytes)
        return bounded.truncated
    }

    override suspend fun clearDeviceLogs(): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.OTHER },
            stepNameProvider = { it.deriveStepPhase(isClearLike = false) },
            callLabel = "clearDeviceLogs()",
        ) {
            shell.clearLogcat()
            this
        }

    override suspend fun clearAppData(): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.CLEAR_DATA },
            stepNameProvider = { it.deriveStepPhase(isClearLike = true) },
            callLabel = "clearAppData()",
        ) {
            coverage?.save()
            shell.clearPackageData(applicationId)
            this
        }

    /**
     * Clears app data for automatic test isolation, preserving previously granted runtime
     * permissions and waiting out Google Play services' 10-second post-restore window on API levels
     * 31 to 34 so restore credentials from a previous test are also removed.
     */
    internal suspend fun clearAppDataForIsolation() {
        val grantedPermissions =
            try {
                shell.grantedRuntimePermissions(applicationId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning(
                    "Failed to read granted runtime permissions for $applicationId on " +
                        "$serialNumber: ${e.message}"
                )
                emptyList()
            }
        if (apiLevel <= RestoreCredentialWindowTracker.MAX_AFFECTED_API_LEVEL) {
            val remaining = restoreWindowTracker.remainingWindow(serialNumber)
            if (remaining > KotlinDuration.ZERO) {
                logger.info(
                    "Waiting $remaining on $serialNumber (API $apiLevel) so Google Play services " +
                        "clears any restore credential from the previous restore."
                )
                delay(remaining)
            }
            restoreWindowTracker.clear(serialNumber)
        }
        clearAppData()
        shell.grantRuntimePermissions(applicationId, grantedPermissions)
    }

    override suspend fun pullFile(
        devicePath: String,
        hostDestination: Path,
    ): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.OTHER },
            stepNameProvider = { it.deriveStepPhase(isClearLike = false) },
            callLabel = "pullFile(\"${devicePath.substringAfterLast('/')}\")",
        ) {
            shell.pullFile(devicePath, hostDestination)
            this
        }

    override suspend fun installApk(apkFile: Path, options: List<String>): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.OTHER },
            stepNameProvider = { it.deriveStepPhase(isClearLike = false) },
            callLabel = "installApk(\"${apkFile.fileName}\")",
        ) {
            coverage?.beforeUninstall()
            cachedRunner = null
            shell.installPackage(apkFile, options)
            this
        }

    override suspend fun uninstallApp(): BackupRestoreController =
        recordControllerCall(
            kindProvider = {
                if (it.hasSeenBackup && !it.hasSeenRestore) TestExecutionCapture.StepKind.CLEAR_DATA
                else TestExecutionCapture.StepKind.OTHER
            },
            stepNameProvider = { it.deriveStepPhase(isClearLike = true) },
            callLabel = "uninstallApp()",
        ) {
            coverage?.beforeUninstall()
            cachedRunner = null
            shell.uninstallPackage(applicationId)
            restoreWindowTracker.clear(serialNumber)
            this
        }

    override suspend fun reinstallApp(): BackupRestoreController =
        recordControllerCall(
            kindProvider = {
                if (it.hasSeenBackup && !it.hasSeenRestore) TestExecutionCapture.StepKind.CLEAR_DATA
                else TestExecutionCapture.StepKind.OTHER
            },
            stepNameProvider = { it.deriveStepPhase(isClearLike = true) },
            callLabel = "reinstallApp()",
        ) {
            checkHasTestedApks()
            coverage?.beforeUninstall()
            cachedRunner = null
            shell.uninstallPackage(applicationId)
            restoreWindowTracker.clear(serialNumber)
            for (apk in testedApks) {
                shell.installPackage(apk, BackupRestoreController.DEFAULT_INSTALL_OPTIONS)
            }
            this
        }

    /** Throws if the test runner provided no APK files to install the app again with. */
    private fun checkHasTestedApks() =
        check(testedApks.isNotEmpty()) {
            "No APK files are available to reinstall $applicationId. Run inside an Android " +
                "Gradle Plugin backup test suite targeting $applicationId, or call " +
                "uninstallApp() and installApk() instead."
        }

    /**
     * Returns the installed APK paths of the app, of the other packages whose name contains its
     * application ID, such as its test APK, and of the other packages with an instrumentation that
     * targets the app, or null if none of them is installed.
     *
     * The paths change whenever one of these packages is installed again.
     */
    suspend fun installedApkPaths(): List<String>? {
        val otherTestPackages =
            shell
                .listInstrumentations(applicationId)
                .map { it.substringBefore('/') }
                .filterNot { it.contains(applicationId) }
                .distinct()
        val paths =
            shell.listPackagePaths(applicationId) +
                otherTestPackages.flatMap { shell.listPackagePaths(it) }
        return paths.distinct().sorted().ifEmpty { null }
    }

    /** Turns the screen on and dismisses the keyguard. */
    suspend fun wakeAndDismissKeyguard() {
        shell.wakeAndDismissKeyguard()
    }

    override suspend fun launchApp(
        activityClass: String?,
        intentExtras: Map<String, String>,
        action: String?,
    ): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.OTHER },
            stepNameProvider = { it.deriveStepPhase(isClearLike = false) },
            callLabel =
                if (activityClass != null) "launchApp(\"${activityClass.substringAfterLast('.')}\")"
                else "launchApp()",
        ) {
            coverage?.beforeStart()
            // Keeps the launched app visible on the device screen.
            shell.wakeAndDismissKeyguard()
            if (shell.isKeyguardShowing() == true) {
                logger.warning(
                    "Keyguard is still showing on $serialNumber after wake/dismiss; " +
                        "$applicationId may remain behind the lock screen and not resume in the " +
                        "foreground."
                )
            }
            val component =
                when {
                    activityClass != null -> qualifyActivity(activityClass)
                    action == null -> shell.resolveLauncherActivity(applicationId)
                    else -> null
                }
            shell.startActivity(
                action = action ?: BackupDeviceShell.ACTION_MAIN,
                category = if (action == null) BackupDeviceShell.CATEGORY_LAUNCHER else null,
                component = component,
                packageName = applicationId,
                stringExtras = intentExtras,
            )
            this
        }

    /** Returns [activityClass] as a `package/class` component of the app under test. */
    private fun qualifyActivity(activityClass: String): String =
        when {
            activityClass.contains("/") -> activityClass
            activityClass.startsWith(".") -> "$applicationId/$activityClass"
            !activityClass.contains(".") -> "$applicationId/.$activityClass"
            else -> "$applicationId/$activityClass"
        }

    override suspend fun stopApp(): BackupRestoreController =
        recordControllerCall(
            kindProvider = { TestExecutionCapture.StepKind.OTHER },
            stepNameProvider = { it.deriveStepPhase(isClearLike = false) },
            callLabel = "stopApp()",
        ) {
            coverage?.save()
            shell.forceStop(applicationId)
            this
        }

    private suspend fun <T> recordControllerCall(
        kindProvider: (TestExecutionCapture) -> TestExecutionCapture.StepKind,
        stepNameProvider: (TestExecutionCapture) -> String,
        callLabel: String,
        actionClassName: String? = null,
        beforeRun: ((TestExecutionCapture) -> Unit)? = null,
        afterStepRecorded: ((TestExecutionCapture, T) -> Unit)? = null,
        actionFailureExtractor: ((T) -> String?)? = null,
        block: suspend () -> T,
    ): T {
        val capture = ActiveCaptureContext.current()
        if (capture == null || currentCoroutineContext()[InsideCompositeStepKey] != null) {
            return block()
        }
        capture.captureFirstCallSiteIfNeeded()
        val kind = kindProvider(capture)
        val stepName = stepNameProvider(capture)
        beforeRun?.invoke(capture)
        val result =
            capture.runStep(
                isNumbered = true,
                kind = kind,
                name = stepName,
                controller = this,
                call = callLabel,
                actionClassName = actionClassName,
                actionFailureExtractor = actionFailureExtractor,
                block = block,
            )
        afterStepRecorded?.invoke(capture, result)
        return result
    }

    private fun progressListener(operation: String): BackupProgressListener =
        BackupProgressListener { step ->
            logger.fine("$operation step ${step.step}/${step.totalSteps}: ${step.text}")
            // Before this step, the backup service deletes the data of the app, and the coverage
            // agent with it. Copying the agent again counts towards the timeout of the restore.
            if (step.text == "Restoring $applicationId") coverage?.beforeStart(5.seconds)
        }

    // --- ListenableFuture / Java interoperability implementations ---

    private fun <T> asFuture(block: suspend () -> T): ListenableFuture<T> =
        adbSession.scope.future(ActiveCaptureContext.contextElement()) { block() }

    override fun runOnDeviceAsync(actionClassName: String): ListenableFuture<BackupActionResult> =
        asFuture {
            runOnDevice(actionClassName)
        }

    override fun runOnDeviceAsync(
        actionClassName: String,
        args: Map<String, String>,
    ): ListenableFuture<BackupActionResult> = asFuture { runOnDevice(actionClassName, args) }

    override fun runOnDeviceAsync(
        actionClassName: String,
        args: Map<String, String>,
        timeout: Duration,
    ): ListenableFuture<BackupActionResult> = asFuture {
        runOnDevice(actionClassName, args, timeout)
    }

    override fun runOnDeviceAsync(
        actionClassName: String,
        args: Map<String, String>,
        timeout: Duration,
        waitForDebugger: Boolean,
    ): ListenableFuture<BackupActionResult> = asFuture {
        runOnDevice(actionClassName, args, timeout, waitForDebugger)
    }

    override fun runBackupRestoreFlowAsync(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        runBackupRestoreFlow(storage, outputDir, mode)
    }

    override fun runBackupRestoreFlowAsync(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        runBackupRestoreFlow(storage, outputDir, mode, restoreOn)
    }

    override fun runBackupRestoreFlowAsync(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
        resetMode: AppResetMode,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        runBackupRestoreFlow(storage, outputDir, mode, restoreOn, resetMode)
    }

    override fun runBackupRestoreFlowAsync(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        runBackupRestoreFlow(storages, outputDir, mode)
    }

    override fun runBackupRestoreFlowAsync(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        runBackupRestoreFlow(storages, outputDir, mode, restoreOn)
    }

    override fun runBackupRestoreFlowAsync(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
        resetMode: AppResetMode,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        runBackupRestoreFlow(storages, outputDir, mode, restoreOn, resetMode)
    }

    override fun performBackupAsync(
        mode: BackupTransportMode,
        outputDir: Path,
    ): ListenableFuture<Path> = asFuture { performBackup(mode, outputDir) }

    override fun performBackupAsync(
        mode: BackupTransportMode,
        outputDir: Path,
        timeout: Duration,
    ): ListenableFuture<Path> = asFuture { performBackup(mode, outputDir, timeout) }

    override fun performRestoreAsync(backupFile: Path): ListenableFuture<BackupRestoreController> =
        asFuture {
            performRestore(backupFile)
        }

    override fun performRestoreAsync(
        backupFile: Path,
        timeout: Duration,
    ): ListenableFuture<BackupRestoreController> = asFuture { performRestore(backupFile, timeout) }

    override fun fetchDeviceLogsAsync(
        destinationPath: Path
    ): ListenableFuture<BackupRestoreController> = asFuture { fetchDeviceLogs(destinationPath) }

    override fun fetchDeviceLogsAsync(
        destinationPath: Path,
        duration: Duration,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        fetchDeviceLogs(destinationPath, duration)
    }

    override fun clearDeviceLogsAsync(): ListenableFuture<BackupRestoreController> = asFuture {
        clearDeviceLogs()
    }

    override fun clearAppDataAsync(): ListenableFuture<BackupRestoreController> = asFuture {
        clearAppData()
    }

    override fun pullFileAsync(
        devicePath: String,
        hostDestination: Path,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        pullFile(devicePath, hostDestination)
    }

    override fun installApkAsync(apkFile: Path): ListenableFuture<BackupRestoreController> =
        asFuture {
            installApk(apkFile)
        }

    override fun installApkAsync(
        apkFile: Path,
        options: List<String>,
    ): ListenableFuture<BackupRestoreController> = asFuture { installApk(apkFile, options) }

    override fun uninstallAppAsync(): ListenableFuture<BackupRestoreController> = asFuture {
        uninstallApp()
    }

    override fun reinstallAppAsync(): ListenableFuture<BackupRestoreController> = asFuture {
        reinstallApp()
    }

    override fun launchAppAsync(): ListenableFuture<BackupRestoreController> = asFuture {
        launchApp()
    }

    override fun launchAppAsync(activityClass: String?): ListenableFuture<BackupRestoreController> =
        asFuture {
            launchApp(activityClass)
        }

    override fun launchAppAsync(
        activityClass: String?,
        intentExtras: Map<String, String>,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        launchApp(activityClass, intentExtras)
    }

    override fun launchAppAsync(
        activityClass: String?,
        intentExtras: Map<String, String>,
        action: String?,
    ): ListenableFuture<BackupRestoreController> = asFuture {
        launchApp(activityClass, intentExtras, action)
    }

    override fun stopAppAsync(): ListenableFuture<BackupRestoreController> = asFuture { stopApp() }

    override fun close() {
        // Holds no resources of its own. The ADB session can be shared, and its owner closes it.
    }

    private class FlowStageSpec(
        val kind: TestExecutionCapture.StepKind,
        val name: String,
        val controller: BackupRestoreController,
        val call: String,
    ) {
        val stage: BackupExecutionStage = checkNotNull(kind.stage)
    }

    internal companion object {
        /**
         * Minimum Google Play Services (GmsCore) version code (24.09.13) required by the underlying
         * backup transport emulation service library.
         */
        const val MIN_GMS_VERSION = 240913000

        /**
         * The lowest version code of Google Play services, 26.33.30, that restores cloud and
         * device-to-device backups on Android 16 QPR2 (API level 36.1) and higher.
         */
        const val MIN_GMS_VERSION_CODE_API_36_1 = 263330000L

        private const val LOCAL_ARCHIVE_SUMMARY = "Stored on the device"

        private const val CLOUD_RESTORE_CREDENTIAL_CAVEAT =
            "Note: cloud testing flows restore local-only keys too (even when created with " +
                "isCloudBackupEnabled = false)."

        /**
         * Headroom added to the caller timeout passed to `BackupDeviceShell.instrument` so
         * `withinTimeout` enforces the exact deadline (and stops the app) without racing the inner
         * shell timeout, while still allowing `runOnDevice` calls longer than the 2-minute default.
         */
        private val INSTRUMENT_TIMEOUT_HEADROOM = 1.seconds

        /**
         * Returns whether [error] is a transient Google Play services testing-flow file grant
         * revocation (`Permission Denial` when reading/writing `GmsFileProvider`).
         */
        internal fun isTestingFlowPermissionDenial(error: BackupResult.Error): Boolean {
            val messages =
                generateSequence(error.throwable) { it.cause }
                    .mapNotNull { it.message }
                    .joinToString("\n")
            if (!messages.contains("Permission Denial", ignoreCase = true)) return false
            return error.errorCode == ErrorCode.READ_CONTENT_FAILED ||
                error.errorCode == ErrorCode.WRITE_CONTENT_FAILED ||
                messages.contains("GmsFileProvider", ignoreCase = true) ||
                messages.contains("backup_testing_flows", ignoreCase = true) ||
                messages.contains("com.google.android.gms", ignoreCase = true)
        }

        fun createBackupService(adbSession: AdbSession): Service =
            Service.getInstance(
                adbSession,
                BackupServiceLogger(BackupRestoreControllerImpl::class.java.name),
                MIN_GMS_VERSION,
            )

        /**
         * Returns [error] of the backup service as the [IOException] that [BackupRestoreController]
         * documents: a [BackupRestoreException] with the message of the failure, and the cause that
         * the error code of the service names, or else [fallback]. Cancellations and errors are
         * returned unchanged, so a timeout still cancels the call.
         */
        fun serviceFailure(error: BackupResult.Error, fallback: BackupErrorCode): Throwable =
            when (val failure = error.throwable) {
                is CancellationException,
                is Error -> failure
                else ->
                    BackupRestoreException(
                        causeOf(error.errorCode) ?: fallback,
                        failure.message,
                        failure,
                    )
            }

        /** Returns the cause that [errorCode] of the backup service names, if it names one. */
        private fun causeOf(errorCode: ErrorCode): BackupErrorCode? =
            when (errorCode) {
                ErrorCode.GMSCORE_NOT_FOUND,
                ErrorCode.GMSCORE_IS_TOO_OLD,
                ErrorCode.GMSCORE_IS_TOO_OLD_NO_PLAY_STORE,
                ErrorCode.PLAY_STORE_NOT_INSTALLED -> BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING
                ErrorCode.CANNOT_ENABLE_BMGR,
                ErrorCode.BACKUP_NOT_SUPPORTED,
                ErrorCode.BACKUP_NOT_ACTIVATED,
                ErrorCode.BACKUP_MANAGER_IS_NOT_RUNNING,
                ErrorCode.TRANSPORT_NOT_SELECTED,
                ErrorCode.TRANSPORT_INIT_FAILED -> BackupErrorCode.BMGR_INIT_FAILED
                else -> null
            }

        fun backupFileName(mode: BackupTransportMode): String =
            "backup_${mode.toString().lowercase(Locale.ROOT)}_${UUID.randomUUID()}.zip"

        /** Returns a fresh unique location in [outputDir] for the backup archive of [mode]. */
        fun prepareBackupFile(outputDir: Path, mode: BackupTransportMode): File {
            val dir = outputDir.toFile()
            dir.mkdirs()
            var file: File
            do {
                file = File(dir, backupFileName(mode))
            } while (file.exists())
            return file
        }

        internal fun formatRunOnDeviceCall(actionClassName: String): String =
            if ('.' in actionClassName) {
                "runOnDevice(\"\u2026${actionClassName.substringAfterLast('.')}\")"
            } else {
                "runOnDevice(\"$actionClassName\")"
            }

        internal fun formatFlowDomainCall(verb: String, storages: List<StorageDomain>): String =
            if (storages.size == 1) {
                "$verb ${describeDomain(storages.single())}"
            } else {
                "$verb ${storages.size} storage domains"
            }

        private fun describeDomain(domain: StorageDomain): String =
            when (domain) {
                is StorageDomain.Preference -> "Preference(\"${domain.prefName}\")"
                is StorageDomain.DataStorePreference ->
                    "DataStorePreference(\"${domain.dataStoreName}\")"
                is StorageDomain.Database -> "Database(\"${domain.dbName}\")"
                is StorageDomain.TextFile -> "TextFile(\"${domain.path}\")"
                is StorageDomain.BinaryFile -> "BinaryFile(\"${domain.path}\")"
                is StorageDomain.CustomData ->
                    "CustomData(\"${domain.populateAction.substringAfterLast('.')}\")"
                is StorageDomain.ExcludedData -> "ExcludedData(${describeDomain(domain.domain)})"
                else -> domain.javaClass.simpleName
            }

        internal fun inspectBackupArchive(backupFile: File): Map<String, String> {
            if (!backupFile.isFile) return emptyMap()
            return try {
                ZipFile(backupFile).use { zip ->
                    val entries = LinkedHashMap<String, String>()
                    val enumeration = zip.entries()
                    while (enumeration.hasMoreElements()) {
                        val entry = enumeration.nextElement()
                        if (entry.isDirectory) continue
                        entries[entry.name] = formatByteSize(entry.size.coerceAtLeast(0L))
                    }
                    entries.ifEmpty {
                        mapOf(backupFile.name to formatByteSize(backupFile.length()))
                    }
                }
            } catch (_: Exception) {
                mapOf(backupFile.name to formatByteSize(backupFile.length()))
            }
        }

        /**
         * Returns the size of the authentication data in the archive [backupFile], or 0 if it has
         * none.
         *
         * @throws IOException if the archive can't be read
         */
        internal fun authBackupByteSize(backupFile: File): Long =
            ZipFile(backupFile).use { it.getEntry(Service.AUTH_DATA_FILE)?.size ?: 0L }

        /**
         * Returns the size of the authentication data in [backupFile], or null if [backupFile]
         * cannot be read as a zip archive.
         */
        private fun tryAuthBackupByteSize(backupFile: File): Long? =
            try {
                authBackupByteSize(backupFile)
            } catch (_: IOException) {
                null
            }

        /**
         * Returns whether the archive [backupFile] has authentication data. An archive that can't
         * be read has none.
         */
        private fun hasAuthBackupData(backupFile: File): Boolean =
            (tryAuthBackupByteSize(backupFile) ?: 0L) > 0L

        internal fun appendRestoreCredentialLogs(message: String, lines: List<String>): String =
            if (lines.isEmpty()) {
                message
            } else {
                "$message\nGoogle Play services restore credential logs:\n" +
                    lines.joinToString("\n") { "  $it" }
            }

        /**
         * Empties the authentication data of the archive [backupFile], and returns whether it had
         * any. The entry stays in the archive, so that restoring it also empties the authentication
         * data on the device. Deletes the archive if the data can't be removed.
         *
         * @throws IOException if the archive can't be read or rewritten
         */
        internal fun clearAuthBackupData(backupFile: File): Boolean {
            val archive = backupFile.toPath().toAbsolutePath()
            try {
                if (authBackupByteSize(backupFile) == 0L) return false
                val rewritten = Files.createTempFile(archive.parent, backupFile.name, ".tmp")
                try {
                    ZipFile(backupFile).use { zip ->
                        ZipOutputStream(Files.newOutputStream(rewritten)).use { out ->
                            for (entry in zip.entries()) {
                                out.putNextEntry(ZipEntry(entry.name))
                                if (entry.name != Service.AUTH_DATA_FILE) {
                                    zip.getInputStream(entry).use { it.copyTo(out) }
                                }
                                out.closeEntry()
                            }
                        }
                    }
                    Files.move(rewritten, archive, StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    Files.deleteIfExists(rewritten)
                }
                return true
            } catch (e: Exception) {
                Files.deleteIfExists(archive)
                throw IOException("Failed to remove authentication data from ${backupFile.name}", e)
            }
        }

        // Returns null when metadata is missing or unreadable so backupService reports the error.
        private fun readArchiveMetadata(backupFile: Path): BackupMetadata? =
            try {
                Service.getMetadata(backupFile)
            } catch (_: Exception) {
                null
            }

        private fun ServiceType.toTransportMode(): BackupTransportMode =
            when (this) {
                ServiceType.DEVICE_TO_DEVICE -> BackupTransportMode.DEVICE_TO_DEVICE
                ServiceType.CLOUD -> BackupTransportMode.CLOUD_ENCRYPTED
                ServiceType.CLOUD_UNENCRYPTED -> BackupTransportMode.CLOUD_UNENCRYPTED
            }
    }
}

private val OWNER_ONLY_ARCHIVE_PERMISSIONS =
    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)

/**
 * Restricts [path] to owner-only read/write permissions (`0600`) on POSIX filesystems.
 *
 * Ignores non-POSIX filesystems and logs a warning on [IOException] so a best-effort permission
 * change never fails an already-written backup.
 */
internal fun restrictArchivePermissions(path: Path) {
    if (!Files.exists(path)) return
    try {
        Files.setPosixFilePermissions(path, OWNER_ONLY_ARCHIVE_PERMISSIONS)
    } catch (_: UnsupportedOperationException) {
        // Non-POSIX filesystem (for example Windows).
    } catch (e: IOException) {
        Logger.getLogger(BackupRestoreControllerImpl::class.java.name)
            .warning(
                "Failed to restrict permissions on backup archive ${path.fileName}: ${e.message}"
            )
    }
}
