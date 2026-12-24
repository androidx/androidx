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

import androidx.annotation.VisibleForTesting
import com.android.adblib.AdbSession
import com.android.adblib.connectedDevicesTracker
import com.android.adblib.deviceProperties
import com.android.adblib.isOnline
import com.android.adblib.serialNumber
import com.android.adblib.tools.createStandaloneSession
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Parameter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import java.util.IdentityHashMap
import java.util.Locale
import java.util.Properties
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import java.util.logging.Logger
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ExtensionContext.Store.CloseableResource
import org.junit.jupiter.api.extension.ParameterContext
import org.junit.jupiter.api.extension.ParameterResolver
import org.junit.jupiter.api.function.ThrowingConsumer
import org.opentest4j.TestAbortedException

/** Publishes a per-test file attachment to the active JUnit [ExtensionContext], if supported. */
internal fun interface FileAttachmentPublisher {
    fun publish(
        context: ExtensionContext,
        fileName: String,
        mediaType: String,
        writer: (Path) -> Unit,
    ): Path?
}

/**
 * Publishes file attachments through JUnit 5.12+'s `ExtensionContext.publishFile` when present on
 * the runtime classpath, returning `null` on older JUnit Platform versions.
 */
internal object ReflectiveJunitFilePublisher : FileAttachmentPublisher {
    internal class JunitPublishFileBinding(val parseMediaType: Method, val publishFile: Method)

    // JUnit 5.14+ and 6.0+ define org.junit.jupiter.api.MediaType; JUnit 5.12–5.13 defined
    // org.junit.jupiter.api.extension.MediaType.
    internal val MEDIA_TYPE_CLASS_NAMES =
        listOf(
            "org.junit.jupiter.api.MediaType",
            "org.junit.jupiter.api.extension.MediaType",
        )

    private val binding: JunitPublishFileBinding? by lazy { resolveBinding() }

    internal fun resolveBinding(
        targetClass: Class<*> = ExtensionContext::class.java,
        mediaTypeClassNames: List<String> = MEDIA_TYPE_CLASS_NAMES,
    ): JunitPublishFileBinding? = mediaTypeClassNames.firstNotNullOfOrNull { className ->
        try {
            val mediaTypeClass = Class.forName(className, false, targetClass.classLoader)
            val parseMethod = mediaTypeClass.getMethod("parse", String::class.java)
            val publishMethod =
                targetClass.getMethod(
                    "publishFile",
                    String::class.java,
                    mediaTypeClass,
                    ThrowingConsumer::class.java,
                )
            JunitPublishFileBinding(parseMethod, publishMethod)
        } catch (_: Throwable) {
            null
        }
    }

    override fun publish(
        context: ExtensionContext,
        fileName: String,
        mediaType: String,
        writer: (Path) -> Unit,
    ): Path? {
        val resolved = binding ?: return null
        return invokePublishFile(
            target = context,
            parseMediaType = resolved.parseMediaType,
            publishFile = resolved.publishFile,
            fileName = fileName,
            mediaType = mediaType,
            writer = writer,
        )
    }

    // Calls JUnit 5.12+ ExtensionContext.publishFile on the host JVM when present at runtime.
    @Suppress("BanUncheckedReflection")
    internal fun invokePublishFile(
        target: Any,
        parseMediaType: Method,
        publishFile: Method,
        fileName: String,
        mediaType: String,
        writer: (Path) -> Unit,
    ): Path? {
        return try {
            val parsedMediaType = parseMediaType.invoke(null, mediaType)
            var writtenPath: Path? = null
            val action =
                ThrowingConsumer<Path> { path ->
                    path.parent?.let { Files.createDirectories(it) }
                    writer(path)
                    writtenPath = path
                }
            publishFile.invoke(target, fileName, parsedMediaType, action)
            writtenPath
        } catch (e: InvocationTargetException) {
            throw e.targetException ?: e
        }
    }
}

/**
 * A JUnit 5 Jupiter extension that resolves [BackupRestoreController] test parameters.
 *
 * It automatically initializes ADB sessions, selects an online Android device matching target API
 * and serial constraints (specified via system properties or [Device] annotations), handles
 * automatic APK installation for tested and test packages, proactively dismisses
 * lockscreens/keyguards, and sets up data isolation (e.g. running `pm clear`) prior to test
 * execution.
 *
 * Each controller targets the app named by the test class's [BackupRestoreConfig]. Without one, it
 * targets the tested app that the test suite properties name.
 *
 * When a test fails, the extension saves the logs of each device that the test used while it ran,
 * and names the saved files in the test failure. Logs aren't saved for aborted tests, such as a
 * failed assumption. To also save them when a `@BeforeAll` or `@AfterAll` method fails, register
 * the extension on the test class, with `@ExtendWith` or a static `@RegisterExtension` field. To
 * turn off saving logs, set the system property `androidx.test.backup.device.logs.enabled` to
 * `false`. To also save device logs when tests pass, set
 * `androidx.test.backup.report.captureLogcatOnPass` to `true`; to copy raw backup archives into the
 * report artifacts, set `androidx.test.backup.report.includeRawArchives` to `true`.
 *
 * The files are published as JUnit file attachments when the JUnit Platform version supports them,
 * or else saved in a new temporary directory that the extension keeps after the test run.
 */
public class BackupRestoreExtension
internal constructor(
    private val adbSessionProvider: () -> AdbSession,
    private val fileAttachmentPublisher: FileAttachmentPublisher = ReflectiveJunitFilePublisher,
    private val adbTimeoutMs: Long = ADB_TIMEOUT_MS,
    private val deviceLockManager: DeviceSerialLockManager = sharedDeviceLockManager,
    private val suitePropertiesPathProvider: () -> String? = {
        System.getenv(BackupReportKeys.SUITE_PROPERTIES_ENV)
    },
    private val userUnlockTimeoutMs: Long =
        BackupDeviceShell.USER_UNLOCK_TIMEOUT.inWholeMilliseconds,
    private val userUnlockPollIntervalMs: Long =
        BackupDeviceShell.BOOT_POLL_INTERVAL.inWholeMilliseconds,
) : BeforeAllCallback, AfterAllCallback, BeforeEachCallback, AfterEachCallback, ParameterResolver {

    internal constructor(
        adbSessionProvider: () -> AdbSession
    ) : this(adbSessionProvider, ReflectiveJunitFilePublisher)

    internal constructor(
        adbSessionProvider: () -> AdbSession,
        fileAttachmentPublisher: FileAttachmentPublisher,
        suitePropertiesPathProvider: () -> String?,
    ) : this(
        adbSessionProvider = adbSessionProvider,
        fileAttachmentPublisher = fileAttachmentPublisher,
        adbTimeoutMs = ADB_TIMEOUT_MS,
        deviceLockManager = sharedDeviceLockManager,
        suitePropertiesPathProvider = suitePropertiesPathProvider,
    )

    /**
     * Creates an extension, which manages its own ADB session.
     *
     * All extensions in a test run share one session. It is created when a test first requests a
     * [BackupRestoreController] and closed when the test run ends.
     */
    public constructor() : this({ createStandaloneSession() })

    private val logger = Logger.getLogger(BackupRestoreExtension::class.java.name)

    /**
     * Returns the ADB session to resolve parameters with in [context]. Callers must not close it.
     *
     * The session is kept in the store of the root context, so that every extension of the test run
     * shares it, and JUnit closes it when the test run ends.
     */
    internal fun sessionFor(context: ExtensionContext): AdbSession =
        context.root
            .getStore(NAMESPACE)
            .getOrComputeIfAbsent(
                STANDALONE_SESSION_KEY,
                { StandaloneSession(adbSessionProvider()) },
                StandaloneSession::class.java,
            )
            .session

    // JUnit never passes a null context, but its parameters have no nullness annotations.
    override fun supportsParameter(
        @Suppress("InvalidNullabilityOverride") parameterContext: ParameterContext,
        @Suppress("InvalidNullabilityOverride") extensionContext: ExtensionContext,
    ): Boolean = isController(parameterContext.parameter)

    /**
     * Returns the position of the parameter of [parameterContext] among the
     * [BackupRestoreController] parameters of its method or constructor.
     *
     * Device serials, API levels and online devices are assigned to controllers in this order, so
     * that parameters of other types, such as a `@TempDir` path, do not shift the assignment.
     */
    @VisibleForTesting
    internal fun deviceIndexOf(parameterContext: ParameterContext): Int =
        parameterContext.parameter.declaringExecutable.parameters
            .take(parameterContext.index)
            .count { isController(it) }

    /**
     * Returns the [annotationClass] annotation of [testClass], or else of the innermost class that
     * encloses it and has one. Only inner classes, such as `@Nested` test classes, take the
     * annotations of the classes that enclose them.
     */
    internal fun <A : Annotation> findClassAnnotation(
        testClass: Class<*>,
        annotationClass: Class<A>,
    ): A? = classAnnotations(testClass, annotationClass).firstOrNull()

    /**
     * Returns the [annotationClass] annotations of [testClass] and of the classes that enclose it,
     * from innermost to outermost. Only inner classes, such as `@Nested` test classes, take the
     * annotations of the classes that enclose them.
     */
    private fun <A : Annotation> classAnnotations(
        testClass: Class<*>,
        annotationClass: Class<A>,
    ): Sequence<A> =
        generateSequence(testClass) { cls ->
                cls.enclosingClass.takeIf { cls.isMemberClass && !Modifier.isStatic(cls.modifiers) }
            }
            .mapNotNull { it.getAnnotation(annotationClass) }

    // JUnit never passes a null context, but its parameters have no nullness annotations.
    override fun resolveParameter(
        @Suppress("InvalidNullabilityOverride") parameterContext: ParameterContext,
        @Suppress("InvalidNullabilityOverride") extensionContext: ExtensionContext,
    ): Any {
        val requiredClass = extensionContext.requiredTestClass
        val deviceIndex = deviceIndexOf(parameterContext)
        val isConstructorParam = parameterContext.parameter.declaringExecutable is Constructor<*>
        val isPerMethodClassConstructor =
            isConstructorParam &&
                isClassLevelContext(extensionContext) &&
                isPerMethodLifecycle(extensionContext)
        val wasBoundBeforeResolve =
            !isConstructorParam &&
                captureOrNull(extensionContext)
                    ?.let(ActiveCaptureContext::isBoundOnCurrentThread) == true
        val pendingAttempt =
            if (isPerMethodClassConstructor) {
                ensurePendingInstanceCapture(
                    extensionContext,
                    isFirstControllerParam = deviceIndex == 0,
                )
            } else {
                null
            }
        val capture = pendingAttempt?.capture ?: ensureActiveCapture(extensionContext)
        var acquiredLease: DeviceSerialLockManager.LockLease? = null
        var participantRegistered = false
        try {
            val suiteProperties = suiteProperties()
            val applicationId = applicationIdFor(requiredClass, suiteProperties)
            val testApplicationId = testApplicationIdFor(requiredClass)
            val adbSession = sessionFor(extensionContext)
            val agpSerialIds = agpSerialIds(suiteProperties)
            val requests =
                deviceRequestsOf(parameterContext.parameter.declaringExecutable, suiteProperties)
            val request = requests[deviceIndex]
            val deviceAnnotation = parameterContext.parameter.getAnnotation(Device::class.java)
            val role = deviceAnnotation?.role.orEmpty()

            val (devices, unavailableDevices) =
                runBlocking {
                    val connected =
                        withTimeoutOrNull(adbTimeoutMs) {
                            adbSession.connectedDevicesTracker.connectedDevices.first { list ->
                                val serialMatches = list.filter {
                                    it.isOnline && request.matchesSerial(it.serialNumber)
                                }
                                when {
                                    serialMatches.isEmpty() -> false
                                    request.api == 0 &&
                                        request.minApi == 0 &&
                                        request.maxApi == Int.MAX_VALUE -> true
                                    else ->
                                        serialMatches
                                            .map { device ->
                                                async {
                                                    OnlineDevice(
                                                        device.serialNumber,
                                                        device.deviceProperties().api(0),
                                                    )
                                                }
                                            }
                                            .awaitAll()
                                            .any { request.matches(it) }
                                }
                            }
                        } ?: adbSession.connectedDevicesTracker.connectedDevices.value
                    val online =
                        connected
                            .filter { it.isOnline }
                            .map { device ->
                                async {
                                    OnlineDevice(
                                        device.serialNumber,
                                        device.deviceProperties().api(0),
                                    )
                                }
                            }
                            .awaitAll()
                    val nonOnline =
                        connected
                            .filter { !it.isOnline }
                            .map { device ->
                                val info = device.deviceInfoFlow.value
                                val state =
                                    info.deviceState.state.ifBlank {
                                        info.deviceState.name.lowercase(Locale.ROOT)
                                    }
                                UnavailableDevice(info.serialNumber, state)
                            }
                            .sortedBy { it.serialNumber }
                    online to nonOnline
                }

            if (devices.isEmpty()) {
                val errorMsg = noOnlineDevicesMessage(unavailableDevices)
                capture.preconditionFailed = true
                extensionContext.reportPreconditionFailure(
                    BackupErrorCode.NO_ONLINE_DEVICE,
                    errorMsg,
                )
                throw IllegalStateException(errorMsg)
            }

            val executable = parameterContext.parameter.declaringExecutable
            val serialResolution = resolveSerial(deviceAnnotation, deviceIndex, agpSerialIds)
            val ancestors = ancestorCapturesOf(capture)
            val onlineSerialSet = devices.mapTo(HashSet()) { it.serialNumber }
            val pinnedAssigned =
                if (deviceIndex > 0) {
                    capture.assignedSerialsFor(executable)?.takeIf { pinned ->
                        pinned.size == requests.size &&
                            pinned[deviceIndex]?.let { it in onlineSerialSet } == true
                    }
                } else {
                    null
                }
            val assignedSerials: List<String?>
            var preAcquiredLease: DeviceSerialLockManager.LockLease? = null
            if (pinnedAssigned != null) {
                assignedSerials = pinnedAssigned
            } else {
                val fallbackAssigned = assignDevices(requests, devices)
                if (fallbackAssigned[deviceIndex] == null) {
                    val errorMsg =
                        noMatchingDeviceMessage(
                            request = request,
                            role = role,
                            devices = devices,
                            unavailableDevices = unavailableDevices,
                            serialSource = serialResolution.source,
                        )
                    capture.preconditionFailed = true
                    extensionContext.reportPreconditionFailure(
                        BackupErrorCode.NO_MATCHING_DEVICE,
                        errorMsg,
                    )
                    throw IllegalStateException(errorMsg)
                }
                val nonBlocking =
                    tryAssignAndAcquireAvailable(
                        requests = requests,
                        devices = devices,
                        fallbackAssigned = fallbackAssigned,
                        owner = capture,
                        ancestorOwners = ancestors,
                    )
                if (nonBlocking != null) {
                    assignedSerials = nonBlocking.first
                    preAcquiredLease = nonBlocking.second
                    acquiredLease = preAcquiredLease
                } else {
                    assignedSerials = fallbackAssigned
                }
                capture.recordAssignedSerials(executable, assignedSerials)
            }
            val serial = assignedSerials[deviceIndex]!!

            val paramLabel = role.ifEmpty { "parameter $deviceIndex" }
            logger.info("Resolved device: $paramLabel -> $serial (${serialResolution.source})")

            // A parameter without a serial number shares a device only when every device that
            // matches it is bound to, or already taken by, another parameter.
            if (
                request.serialNumber.isEmpty() &&
                    (requests.any { it.serialNumber == serial } ||
                        serial in assignedSerials.take(deviceIndex))
            ) {
                logger.warning(
                    "Controller parameter $deviceIndex" +
                        (if (role.isNotEmpty()) " (role '$role')" else "") +
                        " shares device $serial with another controller parameter, since no other " +
                        "online device matches it."
                )
            }
            val api = devices.first { it.serialNumber == serial }.api

            if (api < MIN_REQUIRED_API) {
                val errorMsg =
                    "Backup & Restore testing requires Android 12 (API level 31) or higher. " +
                        "Detected device/emulator $serial is running API level $api."
                capture.preconditionFailed = true
                extensionContext.reportPreconditionFailure(
                    BackupErrorCode.UNSUPPORTED_API_LEVEL,
                    errorMsg,
                )
                throw IllegalStateException(errorMsg)
            }

            val serialsToLock = assignedSerials.filterNotNull().ifEmpty { listOf(serial) }
            val lease =
                preAcquiredLease
                    ?: deviceLockManager.acquireAll(
                        serials = serialsToLock,
                        owner = capture,
                        ancestorOwners = ancestors,
                        timeoutMs =
                            DeviceSerialLockManager.resolveConfiguredTimeoutMs(suiteProperties),
                    )
            acquiredLease = lease
            pendingAttempt?.addLease(lease)
            capture.addOnClose { lease.close() }

            val deviceImpl =
                BackupRestoreControllerImpl(
                    adbSession = adbSession,
                    serialNumber = serial,
                    apiLevel = api,
                    applicationId = applicationId,
                    testApplicationId = testApplicationId,
                    testedApks = testedApksFor(applicationId, suiteProperties),
                    telemetryPublisher = { key, value ->
                        extensionContext.publishReportEntry(key, value)
                    },
                    restoreWindowTracker = restoreWindowTrackerFor(extensionContext),
                )
            deviceImpl.explicitRole = role

            runBlocking { deviceImpl.deviceShell.waitForBootCompleted() }

            val (currentUser, userState) =
                runBlocking {
                    val user = deviceImpl.deviceShell.currentUser()
                    val state =
                        if (user == null || user == 0) {
                            deviceImpl.deviceShell.waitForUserUnlocked(
                                userId = 0,
                                timeout = userUnlockTimeoutMs.milliseconds,
                                pollInterval = userUnlockPollIntervalMs.milliseconds,
                            )
                        } else {
                            null
                        }
                    user to state
                }

            if (currentUser != null && currentUser != 0) {
                val errorMsg =
                    "Backup tests run as user $currentUser; only the system user (0) is " +
                        "supported. Switch to user 0 (adb shell am switch-user 0)."
                capture.preconditionFailed = true
                extensionContext.reportPreconditionFailure(
                    BackupErrorCode.UNKNOWN_ERROR,
                    errorMsg,
                )
                throw IllegalStateException(errorMsg)
            }

            if (userState != null && userState in BackupDeviceShell.LOCKED_USER_STATES) {
                val hasScreenLock = runBlocking {
                    try {
                        deviceImpl.deviceShell.hasSecureScreenLock()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                val errorMsg =
                    if (hasScreenLock == true) {
                        "Device $serial: user 0 is still locked ($userState) because a screen " +
                            "lock is set. Unlock the device once after boot."
                    } else {
                        "Device $serial: user 0 is still locked ($userState). Unlock the device " +
                            "or wait for boot unlock to finish."
                    }
                capture.preconditionFailed = true
                extensionContext.reportPreconditionFailure(
                    BackupErrorCode.UNKNOWN_ERROR,
                    errorMsg,
                )
                throw IllegalStateException(errorMsg)
            }

            deviceImpl.cachedDeviceFacts =
                cachedDeviceFactsFor(extensionContext, deviceImpl, currentUser, userState)
            deviceImpl.coverage =
                coverageSessionFor(extensionContext, adbSession)
                    .collectorFor(deviceImpl.deviceShell, applicationId, suiteProperties)
            capture.addParticipant(deviceImpl)
            participantRegistered = true
            prepareResolvedController(
                extensionContext,
                capture,
                deviceImpl,
                suiteApks(suiteProperties),
            )

            return deviceImpl
        } catch (t: Throwable) {
            if (pendingAttempt != null) {
                pendingAttempt.failure = t
                try {
                    if (t !is TestAbortedException) {
                        preCapturePendingDeviceLogs(capture)
                    }
                } catch (e: Exception) {
                    logger.warning(
                        "Failed to capture device logs before releasing lock: ${e.message}"
                    )
                } finally {
                    if (!participantRegistered) {
                        acquiredLease?.close()
                    }
                    pendingAttempt.releaseLeases()
                    ActiveCaptureContext.unbindCurrentThread(capture)
                }
            } else {
                if (!participantRegistered) {
                    acquiredLease?.close()
                }
                if (!wasBoundBeforeResolve) {
                    ActiveCaptureContext.unbindCurrentThread(capture)
                    // When constructor parameter resolution fails on a method-scoped context
                    // before beforeEach runs, JUnit skips afterEach and closes the store directly.
                    capture.onUnfinalizedClose = {
                        val failure = extensionContext.executionException?.orElse(null) ?: t
                        finalizeCapture(
                            context = extensionContext,
                            capture = capture,
                            isClassLevel = isClassLevelContext(extensionContext),
                            explicitFailure = failure,
                        )
                    }
                }
            }
            throw t
        }
    }

    /**
     * Prepares [controller] by installing APKs, unlocking the device, and isolating app data.
     *
     * Records the combined preparation work as an unnumbered `"Prepare"` step on [capture].
     */
    @VisibleForTesting
    internal fun prepareResolvedController(
        context: ExtensionContext,
        capture: TestExecutionCapture = ensureActiveCapture(context),
        controller: BackupRestoreControllerImpl,
        apks: List<File>,
    ) {
        val autoClear = isolationPolicyFor(context) == IsolationPolicy.AUTOMATIC
        val prepareCall = buildPrepareCallDescription(apks.isNotEmpty(), autoClear)

        runBlocking(capture.coroutineContext()) {
            capture.runStep(
                isNumbered = false,
                kind = TestExecutionCapture.StepKind.PREPARE,
                name = "Prepare",
                controller = controller,
                call = prepareCall,
            ) {
                // Automatically install tested APKs (main app) and test APKs if provided by AGP
                // test suite task
                installOnce(context, controller, apks)

                // Proactively unlock the emulator lockscreen/keyguard to ensure Credential
                // Protected storage is decrypted and accessible
                try {
                    controller.wakeAndDismissKeyguard()
                } catch (e: Exception) {
                    logger.info("Failed to proactively dismiss keyguard: ${e.message}")
                }

                // Run automatic pm clear before the test starts if policy is AUTOMATIC
                if (autoClear) {
                    logger.info("Initializing test. Running automatic pm clear for isolation.")
                    controller.clearAppDataForIsolation()
                }
            }
        }
    }

    // JUnit never passes a null context, but its parameters have no nullness annotations.
    override fun beforeAll(@Suppress("InvalidNullabilityOverride") context: ExtensionContext) {
        generateSequence(context.parent?.orElse(null)) { it.parent?.orElse(null) }
            .forEach(::evictUnclaimedPendingCaptureForCurrentThread)
        ensureActiveCapture(context, forceClassLevel = true)
    }

    // JUnit never passes a null context, but its parameters have no nullness annotations.
    override fun beforeEach(@Suppress("InvalidNullabilityOverride") context: ExtensionContext) {
        generateSequence(context.parent?.orElse(null)) { it.parent?.orElse(null) }
            .forEach { captureOrNull(it)?.sealSharedPrefix() }
        claimPendingInstanceCapture(context)
        val capture = ensureActiveCapture(context, forceClassLevel = false)
        if (context.executionException?.orElse(null) == null) {
            acquireInheritedDeviceLocks(capture)
        }
    }

    // JUnit never passes a null context, but its parameters have no nullness annotations.
    override fun afterEach(@Suppress("InvalidNullabilityOverride") context: ExtensionContext) {
        if (captureOrNull(context) == null && context.executionException?.orElse(null) != null) {
            claimPendingInstanceCapture(context)
        }
        finalizeExecution(context, isClassLevel = false)
    }

    // JUnit never passes a null context, but its parameters have no nullness annotations.
    override fun afterAll(@Suppress("InvalidNullabilityOverride") context: ExtensionContext) {
        evictAllUnclaimedPendingCaptures(context)
        generateSequence(context.parent?.orElse(null)) { it.parent?.orElse(null) }
            .forEach(::evictUnclaimedPendingCaptureForCurrentThread)
        finalizeExecution(context, isClassLevel = true)
    }

    /** Records that the test or the test class of [context] uses [controller]. */
    @VisibleForTesting
    internal fun track(context: ExtensionContext, controller: BackupRestoreControllerImpl) {
        captureOf(context, isClassLevel = isClassLevelContext(context)).addParticipant(controller)
    }

    /** Returns the shared [RestoreCredentialWindowTracker] for the test run of [context]. */
    internal fun restoreWindowTrackerFor(
        context: ExtensionContext
    ): RestoreCredentialWindowTracker =
        context.root
            .getStore(NAMESPACE)
            .getOrComputeIfAbsent(
                RESTORE_WINDOW_TRACKER_KEY,
                { RestoreCredentialWindowTracker() },
                RestoreCredentialWindowTracker::class.java,
            )

    /**
     * Returns the shared [BackupCoverageSession] for the test run of [context]. JUnit closes it
     * before the ADB session, which is created first.
     */
    private fun coverageSessionFor(
        context: ExtensionContext,
        adbSession: AdbSession,
    ): BackupCoverageSession =
        context.root
            .getStore(NAMESPACE)
            .getOrComputeIfAbsent(
                COVERAGE_SESSION_KEY,
                { BackupCoverageSession(adbSession.scope) },
                BackupCoverageSession::class.java,
            )

    /** Returns cached [DeviceFacts] for [controller], reading from the device once per serial. */
    internal fun cachedDeviceFactsFor(
        context: ExtensionContext,
        controller: BackupRestoreControllerImpl,
    ): DeviceFacts =
        cachedDeviceFactsFor(context, controller) {
            DeviceFactsReader.read(controller.deviceShell, controller.apiLevel)
        }

    /**
     * Returns cached [DeviceFacts] for [controller], reusing [currentUser] and [userState] when
     * reading from the device for the first time.
     */
    internal fun cachedDeviceFactsFor(
        context: ExtensionContext,
        controller: BackupRestoreControllerImpl,
        currentUser: Int?,
        userState: String?,
    ): DeviceFacts =
        cachedDeviceFactsFor(context, controller) {
            DeviceFactsReader.read(
                controller.deviceShell,
                controller.apiLevel,
                currentUser,
                userState,
            )
        }

    private fun cachedDeviceFactsFor(
        context: ExtensionContext,
        controller: BackupRestoreControllerImpl,
        reader: suspend () -> DeviceFacts,
    ): DeviceFacts =
        context.root
            .getStore(NAMESPACE)
            .getOrComputeIfAbsent(
                DeviceFactsKey(controller.serialNumber),
                {
                    val facts = runBlocking { reader() }
                    logger.info(
                        DeviceFactsReader.formatPreflightSummary(controller.serialNumber, facts)
                    )
                    for (warning in
                        DeviceFactsReader.preflightWarnings(controller.serialNumber, facts)) {
                        logger.warning(warning)
                    }
                    facts
                },
                DeviceFacts::class.java,
            )

    private fun ancestorCapturesOf(capture: TestExecutionCapture): Set<Any> =
        generateSequence(capture.parent) { it.parent }.toSet()

    private fun tryAssignAndAcquireAvailable(
        requests: List<DeviceRequest>,
        devices: List<OnlineDevice>,
        fallbackAssigned: List<String?>,
        owner: Any,
        ancestorOwners: Set<Any>,
    ): Pair<List<String?>, DeviceSerialLockManager.LockLease>? {
        val fallbackDistinct = fallbackAssigned.filterNotNull().distinct().size
        val excluded = HashSet<String>()
        while (true) {
            val available =
                deviceLockManager.availableSerials(
                    serials = devices.map { it.serialNumber },
                    owner = owner,
                    ancestorOwners = ancestorOwners,
                ) - excluded
            val candidateDevices = devices.filter {
                it.serialNumber in available && it.api >= MIN_REQUIRED_API
            }
            val candidateAssigned = assignDevices(requests, candidateDevices)
            val preservesMatches =
                candidateAssigned.indices.all { i ->
                    fallbackAssigned[i] == null || candidateAssigned[i] != null
                }
            val preservesDistinctness =
                candidateAssigned.filterNotNull().distinct().size >= fallbackDistinct
            if (!preservesMatches || !preservesDistinctness) return null
            val candidateSerials = candidateAssigned.filterNotNull()
            if (candidateSerials.isEmpty()) return null
            val lease =
                deviceLockManager.tryAcquireAll(
                    serials = candidateSerials,
                    owner = owner,
                    ancestorOwners = ancestorOwners,
                )
            if (lease != null) return candidateAssigned to lease
            val stillAvailable =
                deviceLockManager.availableSerials(
                    serials = candidateSerials,
                    owner = owner,
                    ancestorOwners = ancestorOwners,
                )
            val newlyBusy = candidateSerials.filter { it !in stillAvailable }
            if (newlyBusy.isEmpty() || !excluded.addAll(newlyBusy)) return null
        }
    }

    private fun preCapturePendingDeviceLogs(capture: TestExecutionCapture) {
        capture.deviceLogsPreCaptured = true
        val suiteProps = suiteProperties()
        val deviceLogsEnabled =
            !BackupReportKeys.readProperty(suiteProps, BackupReportKeys.PROP_DEVICE_LOGS_ENABLED)
                .equals("false", ignoreCase = true)
        if (!deviceLogsEnabled) return
        val controllers = capture.allControllers()
        if (controllers.isEmpty()) return
        val window = Duration.between(capture.start, Instant.now()).plusSeconds(1)
        for (controller in controllers) {
            if (capture.preCapturedLogcat(controller.serialNumber) != null) continue
            try {
                val tempFile = Files.createTempFile("backup-pending-logcat-", ".txt")
                val truncated =
                    try {
                        runBlocking {
                            withTimeout(DEVICE_LOGS_TIMEOUT_MS) {
                                controller.saveBoundedDeviceLogs(
                                    tempFile,
                                    window,
                                    MAX_LOGCAT_BYTES,
                                )
                            }
                        }
                    } catch (e: Exception) {
                        Files.deleteIfExists(tempFile)
                        throw e
                    }
                capture.recordPreCapturedLogcat(controller.serialNumber, tempFile, truncated)
            } catch (e: Exception) {
                capture.recordPreCapturedLogcat(controller.serialNumber, null, truncated = false)
                logger.warning(
                    "Failed to save the logs of ${controller.serialNumber}: ${e.message}"
                )
            }
        }
    }

    private fun acquireInheritedDeviceLocks(capture: TestExecutionCapture) {
        val ancestors = ancestorCapturesOf(capture)
        if (ancestors.isEmpty()) return
        val inheritedSerials =
            ancestors.flatMap { ancestor -> deviceLockManager.serialsHeldBy(ancestor) }.distinct()
        if (inheritedSerials.isEmpty()) return
        val lease =
            deviceLockManager.acquireAll(
                serials = inheritedSerials,
                owner = capture,
                ancestorOwners = ancestors,
                timeoutMs = DeviceSerialLockManager.resolveConfiguredTimeoutMs(suiteProperties()),
            )
        capture.addOnClose { lease.close() }
    }

    private fun isPerMethodLifecycle(context: ExtensionContext): Boolean =
        when (context.testInstanceLifecycle?.orElse(null)) {
            TestInstance.Lifecycle.PER_CLASS -> false
            TestInstance.Lifecycle.PER_METHOD -> true
            null ->
                findClassAnnotation(context.requiredTestClass, TestInstance::class.java)?.value !=
                    TestInstance.Lifecycle.PER_CLASS
        }

    /**
     * Returns a per-instance [PendingInstanceCapture] for a [TestInstance.Lifecycle.PER_METHOD]
     * constructor parameter.
     *
     * Keeps constructor `"Prepare"` steps and logs off the enclosing class capture, and registers
     * [TestExecutionCapture.onUnfinalizedClose] in case construction fails before [beforeEach]
     * runs.
     */
    private fun ensurePendingInstanceCapture(
        classContext: ExtensionContext,
        isFirstControllerParam: Boolean,
    ): PendingInstanceCapture {
        generateSequence(classContext) { it.parent?.orElse(null) }
            .forEach { captureOrNull(it)?.sealSharedPrefix() }
        val parentClassCapture =
            generateSequence(classContext) { it.parent?.orElse(null) }
                .firstNotNullOfOrNull(::captureOrNull)
        val threadId = currentThreadId()
        val pool = pendingCapturePool(classContext, create = true)!!
        if (isFirstControllerParam) {
            pool.remove(threadId)?.close()
            val adoptedFromOuter =
                generateSequence(classContext.parent?.orElse(null)) { it.parent?.orElse(null) }
                    .firstNotNullOfOrNull { ancestor ->
                        pendingCapturePool(ancestor, create = false)?.remove(threadId)
                    }
            if (adoptedFromOuter != null) {
                adoptedFromOuter.capture.testClassName = resolveTestClassName(classContext)
                adoptedFromOuter.capture.parent = parentClassCapture
                adoptedFromOuter.capture.includeRawArchives = isIncludeRawArchivesEnabled()
                bindPendingUnfinalizedClose(classContext, adoptedFromOuter)
                pool.put(threadId, adoptedFromOuter)?.close()
            }
        }
        val pending =
            pool.getOrPut(threadId) {
                val created =
                    TestExecutionCapture(
                        start = Instant.now(),
                        isShared = false,
                        testClassName = resolveTestClassName(classContext),
                        testMethodName = null,
                        parent = parentClassCapture,
                        includeRawArchives = isIncludeRawArchivesEnabled(),
                    )
                PendingInstanceCapture(created).also { createdPending ->
                    bindPendingUnfinalizedClose(classContext, createdPending)
                }
            }
        ActiveCaptureContext.pushCurrentThread(pending.capture)
        return pending
    }

    private fun bindPendingUnfinalizedClose(
        classContext: ExtensionContext,
        pending: PendingInstanceCapture,
    ) {
        pending.capture.onUnfinalizedClose = {
            val failure = pending.failure ?: classContext.executionException?.orElse(null)
            if (
                failure != null &&
                    (!pending.capture.preconditionFailed ||
                        pending.capture.allControllers().isNotEmpty())
            ) {
                finalizeCapture(
                    context = classContext,
                    capture = pending.capture,
                    isClassLevel = false,
                    explicitFailure = failure,
                    allowPublishReportEntries = false,
                )
            } else {
                ActiveCaptureContext.unbindCurrentThread(pending.capture)
            }
        }
    }

    /**
     * Moves any pending [TestInstance.Lifecycle.PER_METHOD] constructor capture created on the
     * current thread into [methodContext]'s store.
     */
    private fun claimPendingInstanceCapture(methodContext: ExtensionContext) {
        val threadId = currentThreadId()
        val claimed =
            generateSequence(methodContext.parent?.orElse(null)) { it.parent?.orElse(null) }
                .firstNotNullOfOrNull { ancestor ->
                    pendingCapturePool(ancestor, create = false)?.remove(threadId)
                }
                ?.capture ?: return
        claimed.testClassName = resolveTestClassName(methodContext)
        claimed.testMethodName = resolveTestMethodName(methodContext)
        claimed.parent =
            generateSequence(methodContext.parent?.orElse(null)) { it.parent?.orElse(null) }
                .firstNotNullOfOrNull(::captureOrNull)
        claimed.includeRawArchives = isIncludeRawArchivesEnabled()
        claimed.onUnfinalizedClose = {
            if (methodContext.executionException?.orElse(null) != null) {
                finalizeExecution(methodContext, isClassLevel = false)
            }
        }
        claimed.attachLiveEntryPublisher { entries -> methodContext.publishReportEntry(entries) }
        methodContext.getStore(NAMESPACE).put(TestCaptureKey(methodContext.uniqueId), claimed)
    }

    private fun evictUnclaimedPendingCaptureForCurrentThread(classContext: ExtensionContext) {
        pendingCapturePool(classContext, create = false)?.remove(currentThreadId())?.close()
    }

    private fun evictAllUnclaimedPendingCaptures(classContext: ExtensionContext) {
        classContext
            .getStore(NAMESPACE)
            .remove(
                PendingInstanceCaptureKey(classContext.uniqueId),
                PendingInstanceCapturePool::class.java,
            )
            ?.close()
    }

    private fun pendingCapturePool(
        classContext: ExtensionContext,
        create: Boolean,
    ): PendingInstanceCapturePool? {
        val store = classContext.getStore(NAMESPACE)
        val key = PendingInstanceCaptureKey(classContext.uniqueId)
        return if (create) {
            store.getOrComputeIfAbsent(
                key,
                { PendingInstanceCapturePool() },
                PendingInstanceCapturePool::class.java,
            )
        } else {
            store.get(key, PendingInstanceCapturePool::class.java)
        }
    }

    @Suppress("DEPRECATION") private fun currentThreadId(): Long = Thread.currentThread().id

    private fun ensureActiveCapture(
        context: ExtensionContext,
        forceClassLevel: Boolean? = null,
    ): TestExecutionCapture {
        val isClassLevel = forceClassLevel ?: isClassLevelContext(context)
        val capture = captureOf(context, isClassLevel)
        ActiveCaptureContext.pushCurrentThread(capture)
        return capture
    }

    /**
     * Returns or creates the [TestExecutionCapture] for [context].
     *
     * Creating on first access lets constructor injection before [beforeEach] share the test's
     * capture.
     */
    private fun captureOf(context: ExtensionContext, isClassLevel: Boolean): TestExecutionCapture =
        context
            .getStore(NAMESPACE)
            .getOrComputeIfAbsent(
                TestCaptureKey(context.uniqueId),
                {
                    val parentCapture =
                        generateSequence(context.parent?.orElse(null)) {
                                it.parent?.orElse(null)
                            }
                            .mapNotNull { captureOrNull(it) }
                            .firstOrNull()
                    TestExecutionCapture(
                            start = Instant.now(),
                            isShared = isClassLevel,
                            testClassName = resolveTestClassName(context),
                            testMethodName =
                                if (isClassLevel) null else resolveTestMethodName(context),
                            parent = parentCapture,
                            includeRawArchives = isIncludeRawArchivesEnabled(),
                        )
                        .also { created ->
                            created.onUnfinalizedClose = {
                                if (context.executionException?.orElse(null) != null) {
                                    finalizeExecution(context, isClassLevel)
                                }
                            }
                            if (!isClassLevel) {
                                created.attachLiveEntryPublisher { entries ->
                                    context.publishReportEntry(entries)
                                }
                            }
                        }
                },
                TestExecutionCapture::class.java,
            )

    @VisibleForTesting
    internal fun captureOrNull(context: ExtensionContext): TestExecutionCapture? =
        context
            .getStore(NAMESPACE)
            .get(TestCaptureKey(context.uniqueId), TestExecutionCapture::class.java)

    /** Finalizes the [TestExecutionCapture] recorded for [context], if one exists. */
    private fun finalizeExecution(context: ExtensionContext, isClassLevel: Boolean) {
        // Without its own capture, the test didn't run: another extension's beforeEach failed
        // first.
        val capture = captureOrNull(context) ?: return
        finalizeCapture(context, capture, isClassLevel)
    }

    private fun finalizeCapture(
        context: ExtensionContext,
        capture: TestExecutionCapture,
        isClassLevel: Boolean,
        explicitFailure: Throwable? = null,
        allowPublishReportEntries: Boolean = true,
    ) {
        if (capture.finalized) {
            ActiveCaptureContext.unbindCurrentThread(capture)
            return
        }
        capture.finalized = true

        ActiveCaptureContext.pushCurrentThread(capture)
        try {
            val failure = explicitFailure ?: context.executionException?.orElse(null)
            if (failure is TestAbortedException) return

            val suiteProps = suiteProperties()
            val shouldPublishDetail =
                allowPublishReportEntries && (!isClassLevel || failure != null)

            val deviceLogsEnabled =
                !BackupReportKeys.readProperty(
                        suiteProps,
                        BackupReportKeys.PROP_DEVICE_LOGS_ENABLED,
                    )
                    .equals("false", ignoreCase = true)
            val captureLogcatOnPass =
                BackupReportKeys.readProperty(
                        suiteProps,
                        BackupReportKeys.PROP_CAPTURE_LOGCAT_ON_PASS,
                    )
                    .equals("true", ignoreCase = true)
            val shouldSaveLogcat =
                deviceLogsEnabled && (failure != null || (!isClassLevel && captureLogcatOnPass))

            val savedLogcatFiles = LinkedHashMap<String, TestExecutionCapture.SavedLogcatFile>()
            if (shouldSaveLogcat) {
                val controllers = capture.allControllers()
                // The device clock that dates the logs is read to the second.
                val window = Duration.between(capture.start, Instant.now()).plusSeconds(1)
                var fallbackDir: Path? = null
                for (controller in controllers) {
                    try {
                        val preCaptured = capture.preCapturedLogcat(controller.serialNumber)
                        if (capture.deviceLogsPreCaptured) {
                            val preCapturedFile = preCaptured?.file
                            if (preCapturedFile == null || !Files.isRegularFile(preCapturedFile)) {
                                continue
                            }
                        }
                        fun writeDeviceLogs(dest: Path): Boolean {
                            val preCapturedFile = preCaptured?.file
                            if (preCapturedFile != null && Files.isRegularFile(preCapturedFile)) {
                                Files.copy(
                                    preCapturedFile,
                                    dest,
                                    StandardCopyOption.REPLACE_EXISTING,
                                )
                                return preCaptured.truncated
                            }
                            return runBlocking {
                                withTimeout(DEVICE_LOGS_TIMEOUT_MS) {
                                    controller.saveBoundedDeviceLogs(
                                        dest,
                                        window,
                                        MAX_LOGCAT_BYTES,
                                    )
                                }
                            }
                        }
                        val fileName = "logcat-${fileSafe(controller.serialNumber)}.txt"
                        var savedPath: Path? = null
                        var logcatTruncated = false
                        var attached = false
                        var deviceReadFailed = false
                        if (shouldPublishDetail) {
                            try {
                                savedPath =
                                    fileAttachmentPublisher.publish(
                                        context,
                                        fileName,
                                        TestExecutionCapture.MEDIA_TYPE_TEXT_UTF8,
                                    ) { path ->
                                        try {
                                            logcatTruncated = writeDeviceLogs(path)
                                        } catch (e: Exception) {
                                            deviceReadFailed = true
                                            throw e
                                        }
                                    }
                                attached = savedPath != null
                            } catch (e: Exception) {
                                if (deviceReadFailed) throw e
                                logger.warning(
                                    "Failed to attach the logs of ${controller.serialNumber}: ${e.message}"
                                )
                            }
                        }
                        if (savedPath == null && failure != null) {
                            val dir =
                                fallbackDir
                                    ?: Files.createDirectories(
                                            fallbackDeviceLogsDir(context)
                                                .resolve(fallbackLogDirName(context))
                                        )
                                        .also { fallbackDir = it }
                            val fallbackFile = dir.resolve(fileName)
                            logcatTruncated = writeDeviceLogs(fallbackFile)
                            savedPath = fallbackFile
                            attached = false
                        }
                        if (savedPath != null) {
                            logger.info(
                                "Saved the logs of ${controller.serialNumber} to $savedPath"
                            )
                            failure?.addSuppressed(DeviceLogsNotice(savedPath))
                            savedLogcatFiles[controller.serialNumber] =
                                TestExecutionCapture.SavedLogcatFile(
                                    path = savedPath,
                                    truncated = logcatTruncated,
                                    attached = attached,
                                )
                        }
                    } catch (e: Exception) {
                        logger.warning(
                            "Failed to save the logs of ${controller.serialNumber}: ${e.message}"
                        )
                    }
                }
            }

            val finalized =
                if (shouldPublishDetail || failure != null) {
                    try {
                        capture.buildFinalizedReport(
                            savedLogcatFiles = savedLogcatFiles,
                            failure = failure,
                            suiteProperties = suiteProps,
                            filePublisher =
                                if (shouldPublishDetail) {
                                    { fileName, mediaType, writer ->
                                        fileAttachmentPublisher.publish(
                                            context,
                                            fileName,
                                            mediaType,
                                            writer,
                                        )
                                    }
                                } else {
                                    null
                                },
                        )
                    } catch (e: Exception) {
                        logger.warning(
                            "Failed to build report details for ${context.displayName}: ${e.message}"
                        )
                        null
                    }
                } else {
                    null
                }

            if (shouldPublishDetail && finalized != null) {
                try {
                    capture.publishFinalEntries(finalized.record.toReportEntries()) { entries ->
                        context.publishReportEntry(entries)
                    }
                } catch (e: Exception) {
                    logger.warning(
                        "Failed to publish report entries for ${context.displayName}: ${e.message}"
                    )
                }
            }

            if (failure != null) {
                finalized?.failureNoticeText?.let { notice ->
                    failure.addSuppressed(FailureSummaryNotice(notice))
                }
            }

            if (allowPublishReportEntries && (!isClassLevel || failure != null)) {
                capture.publishStepByStepTelemetryIfNeeded(failure) { key, value ->
                    context.publishReportEntry(key, value)
                }
            }
        } finally {
            capture.close()
        }
    }

    /**
     * Returns the temporary directory for the device logs of failed tests when JUnit file
     * attachments are unavailable.
     */
    private fun fallbackDeviceLogsDir(context: ExtensionContext): Path =
        context.root
            .getStore(NAMESPACE)
            .getOrComputeIfAbsent(
                DEVICE_LOGS_DIR_KEY,
                { Files.createTempDirectory("backup-test-logs") },
                Path::class.java,
            )

    private fun fallbackLogDirName(context: ExtensionContext): String {
        val classPart = context.testClass.orElse(null)?.simpleName.orEmpty().ifEmpty { "test" }
        val methodPart = context.testMethod.orElse(null)?.name.orEmpty()
        val label = if (methodPart.isNotEmpty()) "$classPart.$methodPart" else classPart
        return "${fileSafe(label)}-${fallbackLogCounter.incrementAndGet()}"
    }

    /**
     * Returns [name] sanitized for file names by replacing disallowed characters 1-for-1 with `_`.
     */
    private fun fileSafe(name: String): String {
        val sanitized =
            buildString(name.length) {
                for (ch in name) {
                    if (
                        ch in 'a'..'z' ||
                            ch in 'A'..'Z' ||
                            ch in '0'..'9' ||
                            ch == '.' ||
                            ch == '_' ||
                            ch == '-'
                    ) {
                        append(ch)
                    } else {
                        append('_')
                    }
                }
            }
        return if (sanitized.isEmpty() || sanitized == "." || sanitized == "..") "test"
        else sanitized
    }

    private fun isClassLevelContext(context: ExtensionContext): Boolean =
        context.testMethod.orElse(null) == null

    private fun resolveTestClassName(context: ExtensionContext): String? =
        context.testClass.orElse(null)?.name

    private fun resolveTestMethodName(context: ExtensionContext): String? =
        context.testMethod.orElse(null)?.name

    private fun buildPrepareCallDescription(hasApks: Boolean, autoClear: Boolean): String =
        buildList {
            if (hasApks) add("Install APKs")
            add(if (hasApks) "unlock device" else "Unlock device")
            if (autoClear) add("clear app data")
        }
        .joinToString(", ")

    /**
     * Returns the devices that the [BackupRestoreController] parameters of [executable] ask for, in
     * the order of the parameters.
     *
     * @throws IllegalArgumentException if the [Device] of a parameter has a negative API level, a
     *   [Device.minApi] above its [Device.maxApi], or a [Device.api] or a system property API level
     *   outside them
     */
    internal fun deviceRequestsOf(
        executable: Executable,
        suiteProperties: Properties = Properties(),
    ): List<DeviceRequest> {
        val agpSerials = agpSerialIds(suiteProperties)
        return executable.parameters
            .filter { isController(it) }
            .mapIndexed { index, parameter ->
                val device = parameter.getAnnotation(Device::class.java)
                val api = device?.api ?: 0
                val minApi = device?.minApi ?: 0
                val maxApi = device?.maxApi ?: Int.MAX_VALUE
                val role = device?.role.orEmpty()
                val where =
                    "controller parameter $index" + if (role.isEmpty()) "" else " (role '$role')"
                listOf("api" to api, "minApi" to minApi, "maxApi" to maxApi)
                    .firstOrNull { it.second < 0 }
                    ?.let { (name, value) ->
                        throw IllegalArgumentException(
                            "The @Device of $where sets $name to $value, but an API level can't " +
                                "be negative."
                        )
                    }
                require(minApi <= maxApi) {
                    "The @Device of $where sets minApi to $minApi, above its maxApi of $maxApi."
                }
                require(api == 0 || api in minApi..maxApi) {
                    "The @Device of $where asks for API level $api, but its minApi and maxApi " +
                        "allow only ${apiRange(minApi, maxApi)}."
                }
                val property = apiProperty(index)
                if (property != null) {
                    require(property.second == 0 || property.second in minApi..maxApi) {
                        "The system property ${property.first} asks for API level " +
                            "${property.second}, but the @Device of $where allows only " +
                            "${apiRange(minApi, maxApi)}. Use an API level in that range" +
                            if (property.first == PROP_DEVICE_API) {
                                ", or $PROP_DEVICE_APIS for an API level per parameter."
                            } else {
                                "."
                            }
                    }
                }
                val resolvedSerial = resolveSerial(device, index, agpSerials)
                val allowedSerials =
                    if (resolvedSerial.serialNumber.isEmpty()) agpSerials else emptyList()
                DeviceRequest(
                    serialNumber = resolvedSerial.serialNumber,
                    api = requestedApi(device, index),
                    minApi = minApi,
                    maxApi = maxApi,
                    allowedSerials = allowedSerials,
                )
            }
    }

    /**
     * Returns the serial numbers of the [devices] assigned to [requests], in the order of
     * [requests], or null for a request that no device matches.
     *
     * A request for a serial number gets the device with that serial number. The other requests
     * each get a device of their own when enough devices match them: in order, each takes the first
     * free device that matches it (ordered by [DeviceRequest.allowedSerials] when set, otherwise by
     * serial number), and earlier requests move to other devices that match them if that frees one
     * for it. A request that can't get a device of its own shares the first device that matches it.
     */
    internal fun assignDevices(
        requests: List<DeviceRequest>,
        devices: List<OnlineDevice>,
    ): List<String?> {
        val sortedDevices = devices.sortedBy { it.serialNumber }
        val matching = requests.map { request ->
            if (request.allowedSerials.isNotEmpty()) {
                val order = request.allowedSerials.withIndex().associate { (i, s) -> s to i }
                sortedDevices
                    .filter { request.matches(it) }
                    .sortedBy { order[it.serialNumber] ?: Int.MAX_VALUE }
            } else {
                sortedDevices.filter { request.matches(it) }
            }
        }
        val bound = requests.map { it.serialNumber }.filterTo(HashSet()) { it.isNotEmpty() }
        val owners = HashMap<String, Int>()

        // Finds a device of its own for the request at [index], if necessary by moving requests to
        // other devices that match them, and returns whether there is one.
        fun place(index: Int, visited: MutableSet<String>): Boolean {
            val candidates = matching[index].map { it.serialNumber }.filter { it !in bound }
            val free = candidates.firstOrNull { it !in owners }
            if (free != null) {
                owners[free] = index
                return true
            }
            for (serial in candidates) {
                if (visited.add(serial) && place(owners.getValue(serial), visited)) {
                    owners[serial] = index
                    return true
                }
            }
            return false
        }

        requests.indices
            .filter { requests[it].serialNumber.isEmpty() }
            .forEach { place(it, HashSet()) }
        val assigned = owners.entries.associate { (serial, index) -> index to serial }
        return requests.mapIndexed { index, request ->
            val first = matching[index].firstOrNull()?.serialNumber
            if (request.serialNumber.isNotEmpty()) first else assigned[index] ?: first
        }
    }

    /**
     * Returns the failure message when no online devices are connected, listing any
     * [unavailableDevices] (such as unauthorized or offline devices) with a hint.
     */
    internal fun noOnlineDevicesMessage(
        unavailableDevices: List<UnavailableDevice> = emptyList()
    ): String =
        "No online Android devices or emulators were detected via ADB." +
            formatUnavailableDevicesSuffix(unavailableDevices)

    /**
     * Returns the failure message for a controller parameter with the role [role] whose [request]
     * no online device of [devices] matches.
     */
    internal fun noMatchingDeviceMessage(
        request: DeviceRequest,
        role: String,
        devices: List<OnlineDevice>,
        unavailableDevices: List<UnavailableDevice> = emptyList(),
        serialSource: String = "",
    ): String {
        val available = devices.joinToString(", ") { "${it.serialNumber} (API ${it.api})" }
        val range =
            (if (request.minApi != 0) ", minApi=${request.minApi}" else "") +
                (if (request.maxApi != Int.MAX_VALUE) ", maxApi=${request.maxApi}" else "")
        val allowed =
            if (request.serialNumber.isEmpty() && request.allowedSerials.isNotEmpty()) {
                ", AllowedSerials=[${request.allowedSerials.joinToString(", ")}]"
            } else {
                ""
            }
        val serialHint =
            if (
                serialSource == SOURCE_ANNOTATION_SERIAL &&
                    request.serialNumber.isNotEmpty() &&
                    devices.none { it.serialNumber == request.serialNumber }
            ) {
                " (not connected and not bound via $PROP_DEVICE_SERIAL_PREFIX${request.serialNumber})"
            } else {
                ""
            }
        return "Could not find any online devices matching requirements: " +
            "API=${request.api}$range, Serial='${request.serialNumber}'$serialHint$allowed" +
            (if (role.isNotEmpty()) " (role '$role')" else "") +
            ". Available devices: [$available]" +
            formatUnavailableDevicesSuffix(unavailableDevices)
    }

    private fun formatUnavailableDevicesSuffix(
        unavailableDevices: List<UnavailableDevice>
    ): String {
        if (unavailableDevices.isEmpty()) return ""
        val listed = unavailableDevices.joinToString(", ") { "${it.serialNumber} (${it.state})" }
        return " Non-online devices: [$listed]. Accept the USB debugging prompt for unauthorized " +
            "devices or reconnect/restart offline devices."
    }

    /**
     * Returns the serial number of the device that the controller parameter at [deviceIndex] with
     * the annotation [device] asks for, or "" for any device.
     *
     * In order of precedence:
     * 1. `androidx.test.backup.device.serial.<role>`
     * 2. `androidx.test.backup.device.serial.<name>` for `@Device(serial = "<name>")`
     * 3. `@Device(serial = ...)` (never falls through silently if unbound and disconnected)
     * 4. `androidx.test.backup.device.serials[deviceIndex]`
     * 5. `androidx.test.backup.device.serial`
     */
    internal fun requestedSerial(device: Device?, deviceIndex: Int): String =
        resolveSerial(device, deviceIndex).serialNumber

    /**
     * Resolves the serial number and its precedence source for the controller parameter at
     * [deviceIndex] with [device] and optional [agpSerialIds] from test suite properties.
     */
    internal fun resolveSerial(
        device: Device?,
        deviceIndex: Int,
        agpSerialIds: List<String> = emptyList(),
    ): SerialResolution {
        val role = device?.role.orEmpty()
        if (role.isNotEmpty()) {
            val key = "$PROP_DEVICE_SERIAL_PREFIX$role"
            val bound = System.getProperty(key)
            if (!bound.isNullOrEmpty()) return SerialResolution(bound, key)
        }
        val annotationSerial = device?.serial.orEmpty()
        if (annotationSerial.isNotEmpty()) {
            val key = "$PROP_DEVICE_SERIAL_PREFIX$annotationSerial"
            val bound = System.getProperty(key)
            if (!bound.isNullOrEmpty()) return SerialResolution(bound, key)
            return SerialResolution(annotationSerial, SOURCE_ANNOTATION_SERIAL)
        }
        val serials = listProperty(PROP_DEVICE_SERIALS)
        if (deviceIndex < serials.size) {
            return SerialResolution(serials[deviceIndex], "$PROP_DEVICE_SERIALS[$deviceIndex]")
        }
        val global = System.getProperty(PROP_DEVICE_SERIAL)
        if (!global.isNullOrEmpty()) {
            return SerialResolution(global, PROP_DEVICE_SERIAL)
        }
        if (agpSerialIds.isNotEmpty()) {
            return SerialResolution("", PROP_AGP_SERIAL_IDS)
        }
        return SerialResolution("", SOURCE_AUTOMATIC)
    }

    /** Returns the trimmed, non-empty serial numbers from AGP's suite properties. */
    internal fun agpSerialIds(suiteProperties: Properties): List<String> =
        BackupReportKeys.readProperty(suiteProperties, PROP_AGP_SERIAL_IDS)
            .orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /**
     * Returns the API level of the device that the controller parameter at [deviceIndex] with the
     * annotation [device] asks for, or 0 for any API level: the one that [apiProperty] sets, or
     * else the [Device.api] of [device].
     */
    internal fun requestedApi(device: Device?, deviceIndex: Int): Int =
        apiProperty(deviceIndex)?.second ?: device?.api ?: 0

    /**
     * Returns the name and the value of the system property that sets the API level of the
     * controller parameter at [deviceIndex], or null if none does.
     *
     * In order of precedence, that is the entry at [deviceIndex] in
     * `androidx.test.backup.device.apis`, and `androidx.test.backup.device.api`.
     */
    private fun apiProperty(deviceIndex: Int): Pair<String, Int>? {
        val apis = listProperty(PROP_DEVICE_APIS).mapNotNull { it.toIntOrNull() }
        if (deviceIndex < apis.size) return PROP_DEVICE_APIS to apis[deviceIndex]
        return System.getProperty(PROP_DEVICE_API)?.toIntOrNull()?.let { PROP_DEVICE_API to it }
    }

    /** Returns the API levels from [minApi] to [maxApi], as failure messages name them. */
    private fun apiRange(minApi: Int, maxApi: Int): String =
        when {
            maxApi == Int.MAX_VALUE -> "API level $minApi or higher"
            minApi == maxApi -> "API level $minApi"
            minApi == 0 -> "API level $maxApi or lower"
            else -> "API levels $minApi to $maxApi"
        }

    /** Returns the trimmed, non-empty entries of the comma-separated system property [name]. */
    private fun listProperty(name: String): List<String> =
        System.getProperty(name).orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Returns the isolation policy of a controller provided in [context]: the one that the
     * [Isolation] annotation of its test method names, or else that of its test class.
     *
     * A controller that a test class constructor or a `@BeforeAll` method receives has no test
     * method, so it takes the policy of the class.
     */
    internal fun isolationPolicyFor(context: ExtensionContext): IsolationPolicy {
        val isolation =
            context.testMethod.orElse(null)?.getAnnotation(Isolation::class.java)
                ?: findClassAnnotation(context.requiredTestClass, Isolation::class.java)
        return isolation?.value ?: IsolationPolicy.AUTOMATIC
    }

    /**
     * Installs [apks] on the device of [controller], unless this test run already installed them
     * there and neither the app nor its test APKs have been installed again or uninstalled since.
     *
     * The installed APK paths identify an installation, since they change on every install. A test
     * that installs another version of the app or of one of its test APKs, or uninstalls one of
     * them, thus gets [apks] installed again for the next test.
     */
    internal suspend fun installOnce(
        context: ExtensionContext,
        controller: BackupRestoreControllerImpl,
        apks: List<File>,
    ) {
        if (apks.isEmpty()) return
        val store = context.root.getStore(NAMESPACE)
        val key = InstalledApp(controller.serialNumber, controller.applicationId, apks)
        val installed = store.get(key)
        if (installed != null && installed == controller.installedApkPaths()) {
            logger.info("APKs already installed on ${controller.serialNumber}.")
            return
        }
        for (apk in apks) {
            logger.info("Automatically installing APK: ${apk.absolutePath}")
            controller.installApk(apk.toPath())
        }
        store.put(key, controller.installedApkPaths())
    }

    /**
     * Returns the APK files in [paths]: APK files and directories of APK files, separated by
     * [File.pathSeparator].
     */
    internal fun apkFilesIn(paths: String?): List<File> =
        paths
            .orEmpty()
            .split(File.pathSeparator)
            .filter { it.isNotEmpty() }
            .map { File(it) }
            .flatMap { if (it.isDirectory) it.listFiles().orEmpty().asList() else listOf(it) }
            .filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }

    /**
     * Returns the inputs that an Android Gradle Plugin test suite passes to its tests in the
     * properties file at [path], or no properties outside of a test suite or if the file can't be
     * read.
     */
    internal fun suiteProperties(path: String? = suitePropertiesPathProvider()): Properties =
        BackupReportKeys.loadSuiteProperties(path) { e ->
            logger.warning("Failed to load parameters properties file: ${e.message}")
        }

    private fun isIncludeRawArchivesEnabled(suiteProps: Properties = suiteProperties()): Boolean =
        BackupReportKeys.readProperty(suiteProps, BackupReportKeys.PROP_INCLUDE_RAW_ARCHIVES)
            .equals("true", ignoreCase = true)

    /**
     * Returns the ID of the app that the tests of [testClass] target: the
     * [BackupRestoreConfig.applicationId] of [testClass] or of an enclosing class, or else the one
     * of the app that the test suite of [suiteProperties] tests.
     */
    internal fun applicationIdFor(testClass: Class<*>, suiteProperties: Properties): String =
        classAnnotations(testClass, BackupRestoreConfig::class.java)
            .map { it.applicationId }
            .firstOrNull { it.isNotEmpty() }
            ?: BackupReportKeys.readProperty(
                suiteProperties,
                BackupReportKeys.INPUT_TESTED_APPLICATION_ID,
            )
            ?: throw IllegalStateException(
                "No application ID for ${testClass.name}: annotate it with @BackupRestoreConfig, " +
                    "or run it in an Android Gradle Plugin backup test suite."
            )

    /**
     * Returns the package of the test APK whose runner runs the device actions of the tests of
     * [testClass]: the [BackupRestoreConfig.testApplicationId] of [testClass] or of the nearest
     * enclosing class that sets one, or null if none is set. The test APK of an enclosing class
     * doesn't apply when [testClass] or a class in between sets
     * [BackupRestoreConfig.applicationId], because it was chosen for another app.
     */
    internal fun testApplicationIdFor(testClass: Class<*>): String? {
        for (config in classAnnotations(testClass, BackupRestoreConfig::class.java)) {
            if (config.testApplicationId.isNotEmpty()) return config.testApplicationId
            if (config.applicationId.isNotEmpty()) return null
        }
        return null
    }

    /** Returns the APK files of the tested app, then of the test app, of [suiteProperties]. */
    internal fun suiteApks(suiteProperties: Properties): List<File> =
        apkFilesIn(BackupReportKeys.readProperty(suiteProperties, PROP_TESTED_APKS)) +
            apkFilesIn(BackupReportKeys.readProperty(suiteProperties, PROP_TEST_APKS))

    /**
     * Returns the APK files of [applicationId] from [suiteProperties], or an empty list unless the
     * suite names [applicationId] as the application that it tests.
     */
    internal fun testedApksFor(applicationId: String, suiteProperties: Properties): List<Path> {
        val testedAppId =
            BackupReportKeys.readProperty(
                suiteProperties,
                BackupReportKeys.INPUT_TESTED_APPLICATION_ID,
            )
        if (testedAppId != applicationId) return emptyList()
        return apkFilesIn(BackupReportKeys.readProperty(suiteProperties, PROP_TESTED_APKS))
            .map(File::toPath)
    }

    /**
     * Publishes the report entries describing a precondition failure, so that failures detected
     * before a [BackupRestoreController] exists are reported with the same vocabulary that
     * [BackupRestoreControllerImpl] uses for completed executions.
     */
    private fun ExtensionContext?.reportPreconditionFailure(
        errorCode: BackupErrorCode,
        errorMessage: String,
    ) {
        val context = this ?: return
        context.publishReportEntry(BackupReportKeys.STATUS, BackupReportKeys.REPORT_STATUS_FAILURE)
        context.publishReportEntry(BackupReportKeys.ERROR_CODE, errorCode.name)
        context.publishReportEntry(
            BackupReportKeys.FAILURE_STAGE,
            BackupExecutionStage.PRECONDITION.name,
        )
        if (errorMessage.isNotBlank()) {
            context.publishReportEntry(BackupReportKeys.ERROR_MESSAGE, errorMessage)
        }
    }

    /**
     * A standalone ADB session, which JUnit closes when the context it is stored in ends.
     *
     * It is [AutoCloseable] as well as a [CloseableResource]: JUnit 5.13 and later close stored
     * [AutoCloseable] values, and warn about a value that is only a [CloseableResource].
     */
    private class StandaloneSession(val session: AdbSession) : CloseableResource, AutoCloseable {
        override fun close() {
            try {
                session.close()
            } catch (e: Exception) {
                Logger.getLogger(BackupRestoreExtension::class.java.name)
                    .warning("Failed to close the ADB session: ${e.message}")
            }
        }
    }

    /** Wraps an unclaimed [TestInstance.Lifecycle.PER_METHOD] constructor [capture]. */
    private class PendingInstanceCapture(
        val capture: TestExecutionCapture,
        var failure: Throwable? = null,
    ) : CloseableResource, AutoCloseable {
        private val lock = Any()
        private val leases = ArrayList<DeviceSerialLockManager.LockLease>()

        fun addLease(lease: DeviceSerialLockManager.LockLease) {
            synchronized(lock) { leases += lease }
        }

        fun releaseLeases() {
            val toRelease =
                synchronized(lock) {
                    val snapshot = ArrayList(leases)
                    leases.clear()
                    snapshot
                }
            for (lease in toRelease.asReversed()) {
                lease.close()
            }
        }

        override fun close() {
            try {
                capture.close()
            } finally {
                releaseLeases()
            }
        }
    }

    /**
     * Thread-keyed pool of unclaimed [TestInstance.Lifecycle.PER_METHOD] constructor captures on
     * one class context so parallel test threads cannot evict each other's captures or device
     * locks, while store close still releases any orphaned entries.
     */
    private class PendingInstanceCapturePool : CloseableResource, AutoCloseable {
        private val lock = Any()
        private val byThreadId = HashMap<Long, PendingInstanceCapture>()

        fun getOrPut(
            threadId: Long,
            creator: () -> PendingInstanceCapture,
        ): PendingInstanceCapture = synchronized(lock) { byThreadId.getOrPut(threadId, creator) }

        fun put(threadId: Long, pending: PendingInstanceCapture): PendingInstanceCapture? =
            synchronized(lock) { byThreadId.put(threadId, pending) }

        fun remove(threadId: Long): PendingInstanceCapture? =
            synchronized(lock) { byThreadId.remove(threadId) }

        override fun close() {
            val remaining =
                synchronized(lock) {
                    val snapshot = ArrayList(byThreadId.values)
                    byThreadId.clear()
                    snapshot
                }
            for (pending in remaining) {
                pending.close()
            }
        }
    }

    /** Store key of the installed APK paths after [installOnce] installed [apks] on a device. */
    private data class InstalledApp(
        val serialNumber: String,
        val applicationId: String,
        val apks: List<File>,
    )

    /** Store key of the cached [DeviceFacts] for [serialNumber]. */
    private data class DeviceFactsKey(val serialNumber: String)

    /** Store key of the [TestExecutionCapture] of the test or test class with [uniqueId]. */
    private data class TestCaptureKey(val uniqueId: String)

    /**
     * Identifies a pending [TestInstance.Lifecycle.PER_METHOD] constructor [PendingInstanceCapture]
     * on [classUniqueId].
     */
    private data class PendingInstanceCaptureKey(val classUniqueId: String)

    /**
     * Names the failed step and likely backup-rule cause in a test failure.
     *
     * Attached as a suppressed exception without a stack trace.
     */
    private class FailureSummaryNotice(summary: String) : Exception(summary, null, false, false) {
        override fun toString(): String = message.orEmpty()
    }

    /**
     * Names the [file] with the logs of a device in a test failure, as a suppressed exception
     * without a stack trace, which test reports print with the failure.
     */
    private class DeviceLogsNotice(file: Path) :
        Exception("Device logs saved to $file", null, false, false) {
        override fun toString(): String = message.orEmpty()
    }

    /**
     * The device that a [BackupRestoreController] parameter asks for: the one with [serialNumber],
     * or any device in [allowedSerials] (or any device when empty) for "", which runs API level
     * [api], or any API level for 0, and an API level from [minApi] to [maxApi].
     */
    internal data class DeviceRequest(
        val serialNumber: String,
        val api: Int,
        val minApi: Int = 0,
        val maxApi: Int = Int.MAX_VALUE,
        val allowedSerials: List<String> = emptyList(),
    ) {
        /** Returns whether [serial] satisfies this request's serial and allowlist constraints. */
        fun matchesSerial(serial: String): Boolean =
            (serialNumber.isEmpty() || serial == serialNumber) &&
                (allowedSerials.isEmpty() || serial in allowedSerials)

        /** Returns whether [device] is a device that this request asks for. */
        fun matches(device: OnlineDevice): Boolean =
            matchesSerial(device.serialNumber) &&
                (api == 0 || device.api == api) &&
                device.api in minApi..maxApi
    }

    /** Resolved serial number (or "" for pool assignment) together with its precedence source. */
    internal data class SerialResolution(val serialNumber: String, val source: String)

    /** An online device with [serialNumber], which runs API level [api]. */
    internal data class OnlineDevice(val serialNumber: String, val api: Int)

    /** A connected non-online device (such as unauthorized or offline) reported by ADB. */
    internal data class UnavailableDevice(val serialNumber: String, val state: String)

    /**
     * Serializes concurrent test executions in the same JVM that target the same Android device
     * serial number.
     *
     * Detects cross-call hold-and-wait deadlock cycles immediately via the wait-for graph of owner
     * frames. When no explicit timeout is configured via [PROP_DEVICE_LOCK_TIMEOUT_MS], waits
     * behind class-scoped (`isShared`) holders do not time out at [defaultTimeoutMs] so long
     * `PER_CLASS` suites do not spuriously fail waiting classes.
     */
    internal class DeviceSerialLockManager(
        private val defaultTimeoutMs: Long = DEFAULT_TIMEOUT_MS
    ) {
        internal class LockLease(
            val serials: List<String>,
            private val releaseAction: () -> Unit,
        ) : AutoCloseable {
            private val released = AtomicBoolean(false)

            override fun close() {
                if (released.compareAndSet(false, true)) {
                    releaseAction()
                }
            }
        }

        private class OwnerFrame(val owner: Any, var count: Int)

        private class WaitEntry(
            val owner: Any,
            val requestedSerials: List<String>,
            val ancestorOwners: Set<Any>,
        )

        private val guard = ReentrantLock(true)
        private val released = guard.newCondition()
        private val locks = HashMap<String, ArrayList<OwnerFrame>>()
        private val activeWaiters = ArrayList<WaitEntry>()

        /**
         * Atomically acquires exclusive ownership of all [serials] for [owner].
         *
         * Reentrant when the top owner of a serial is [owner] itself or an ancestor capture in
         * [ancestorOwners]. Fails immediately on wait-for cycles. When [timeoutMs] is non-null, it
         * bounds the wait unconditionally; when `null`, [defaultTimeoutMs] bounds waits behind
         * method-level holders while waits behind class-scoped (`isShared`) holders wait without
         * timing out.
         */
        fun acquireAll(
            serials: Collection<String>,
            owner: Any,
            ancestorOwners: Set<Any> = emptySet(),
            timeoutMs: Long? = resolveConfiguredTimeoutMs(),
        ): LockLease {
            if (timeoutMs != null) {
                require(timeoutMs > 0L) { "timeoutMs must be positive: $timeoutMs" }
            }
            val ordered = serials.filter { it.isNotEmpty() }.distinct().sorted()
            if (ordered.isEmpty()) return LockLease(emptyList()) {}
            val effectiveTimeoutMs = timeoutMs ?: defaultTimeoutMs
            var remainingNanos = TimeUnit.MILLISECONDS.toNanos(effectiveTimeoutMs)
            guard.lock()
            try {
                if (ordered.any { serial -> !canAcquireLocked(serial, owner, ancestorOwners) }) {
                    val waitEntry = WaitEntry(owner, ordered, ancestorOwners)
                    activeWaiters.add(waitEntry)
                    try {
                        while (
                            ordered.any { serial ->
                                !canAcquireLocked(serial, owner, ancestorOwners)
                            }
                        ) {
                            findDeadlockCycleLocked(owner)?.let { cycle ->
                                throw IllegalStateException(
                                    "Deadlock detected while waiting for device lock " +
                                        "(requested by $owner): $cycle. Avoid combining " +
                                        "different device serials across class/constructor and " +
                                        "method injection in opposing orders across parallel tests."
                                )
                            }
                            val unboundedClassWait =
                                timeoutMs == null &&
                                    isBlockedByClassHolderLocked(ordered, owner, ancestorOwners)
                            if (!unboundedClassWait && remainingNanos <= 0L) {
                                val blocked = ordered.mapNotNull { serial ->
                                    if (canAcquireLocked(serial, owner, ancestorOwners)) {
                                        null
                                    } else {
                                        val holder = locks[serial]?.lastOrNull()?.owner ?: "unknown"
                                        "$serial (held by $holder)"
                                    }
                                }
                                throw IllegalStateException(
                                    "Timed out after ${effectiveTimeoutMs}ms waiting for device " +
                                        "lock on ${blocked.joinToString(", ")} " +
                                        "(requested by $owner). Increase " +
                                        "$PROP_DEVICE_LOCK_TIMEOUT_MS if the holding test needs " +
                                        "more time."
                                )
                            }
                            try {
                                if (unboundedClassWait) {
                                    released.await()
                                } else {
                                    remainingNanos = released.awaitNanos(remainingNanos)
                                }
                            } catch (e: InterruptedException) {
                                Thread.currentThread().interrupt()
                                throw IllegalStateException(
                                    "Interrupted while waiting for device lock on " +
                                        ordered.joinToString(),
                                    e,
                                )
                            }
                        }
                    } finally {
                        activeWaiters.remove(waitEntry)
                    }
                }
                acquireLocked(ordered, owner)
            } finally {
                guard.unlock()
            }
            return LockLease(ordered) {
                guard.lock()
                try {
                    releaseLocked(ordered, owner)
                } finally {
                    guard.unlock()
                }
            }
        }

        /**
         * Attempts to atomically acquire exclusive ownership of all [serials] for [owner] without
         * waiting, returning the [LockLease] or `null` if any serial is held by another owner.
         */
        fun tryAcquireAll(
            serials: Collection<String>,
            owner: Any,
            ancestorOwners: Set<Any> = emptySet(),
        ): LockLease? {
            val ordered = serials.filter { it.isNotEmpty() }.distinct().sorted()
            if (ordered.isEmpty()) return LockLease(emptyList()) {}
            guard.lock()
            try {
                if (ordered.any { serial -> !canAcquireLocked(serial, owner, ancestorOwners) }) {
                    return null
                }
                acquireLocked(ordered, owner)
            } finally {
                guard.unlock()
            }
            return LockLease(ordered) {
                guard.lock()
                try {
                    releaseLocked(ordered, owner)
                } finally {
                    guard.unlock()
                }
            }
        }

        /** Returns the serial numbers from [serials] that [owner] can currently acquire. */
        fun availableSerials(
            serials: Collection<String>,
            owner: Any,
            ancestorOwners: Set<Any> = emptySet(),
        ): Set<String> {
            guard.lock()
            try {
                return serials
                    .filter { it.isNotEmpty() && canAcquireLocked(it, owner, ancestorOwners) }
                    .toSet()
            } finally {
                guard.unlock()
            }
        }

        /** Returns the sorted serial numbers currently held by [owner]. */
        fun serialsHeldBy(owner: Any): List<String> {
            guard.lock()
            try {
                return locks.entries
                    .filter { (_, stack) -> stack.any { it.owner === owner } }
                    .map { it.key }
                    .sorted()
            } finally {
                guard.unlock()
            }
        }

        /** Returns whether any owner currently holds a lock on [serial]. */
        @VisibleForTesting
        internal fun isLocked(serial: String): Boolean {
            guard.lock()
            try {
                return !locks[serial].isNullOrEmpty()
            } finally {
                guard.unlock()
            }
        }

        private fun acquireLocked(ordered: List<String>, owner: Any) {
            for (serial in ordered) {
                val stack = locks.getOrPut(serial) { ArrayList() }
                val top = stack.lastOrNull()
                if (top != null && top.owner === owner) {
                    top.count++
                } else {
                    stack.add(OwnerFrame(owner, 1))
                }
            }
        }

        private fun canAcquireLocked(
            serial: String,
            owner: Any,
            ancestorOwners: Set<Any>,
        ): Boolean {
            val top = locks[serial]?.lastOrNull() ?: return true
            return top.owner === owner || ancestorOwners.any { it === top.owner }
        }

        private fun isBlockedByClassHolderLocked(
            ordered: List<String>,
            owner: Any,
            ancestorOwners: Set<Any>,
        ): Boolean = ordered.any { serial ->
            !canAcquireLocked(serial, owner, ancestorOwners) &&
                locks[serial].orEmpty().any { frame ->
                    frame.owner !== owner &&
                        ancestorOwners.none { it === frame.owner } &&
                        (frame.owner as? TestExecutionCapture)?.isShared == true
                }
        }

        private fun findDeadlockCycleLocked(startOwner: Any): String? {
            val visited = IdentityHashMap<Any, Boolean>()
            val path = ArrayList<Pair<String, Any>>()

            fun outgoingEdges(current: Any): List<Pair<String, Any>> {
                val edges = ArrayList<Pair<String, Any>>()
                for (wait in activeWaiters) {
                    if (wait.owner === current) {
                        for (serial in wait.requestedSerials) {
                            if (canAcquireLocked(serial, wait.owner, wait.ancestorOwners)) continue
                            val stack = locks[serial] ?: continue
                            for (frame in stack.asReversed()) {
                                if (
                                    frame.owner !== wait.owner &&
                                        wait.ancestorOwners.none { it === frame.owner }
                                ) {
                                    edges.add(serial to frame.owner)
                                }
                            }
                        }
                    } else if (wait.ancestorOwners.any { it === current }) {
                        // An enclosing class capture cannot release its locks until blocked child
                        // executions complete.
                        edges.add("enclosing" to wait.owner)
                    }
                }
                return edges
            }

            fun dfs(current: Any): Boolean {
                for ((label, next) in outgoingEdges(current)) {
                    if (next === startOwner) {
                        path.add(label to next)
                        return true
                    }
                    if (visited.put(next, true) == null) {
                        path.add(label to next)
                        if (dfs(next)) return true
                        path.removeAt(path.lastIndex)
                    }
                }
                return false
            }

            if (!dfs(startOwner)) return null
            return buildString {
                append(startOwner)
                for ((label, node) in path) {
                    append(" --(").append(label).append(")--> ").append(node)
                }
            }
        }

        private fun releaseLocked(serials: Collection<String>, owner: Any) {
            var anyChanged = false
            for (serial in serials) {
                val stack = locks[serial] ?: continue
                val idx = stack.indexOfLast { it.owner === owner }
                if (idx >= 0) {
                    val frame = stack[idx]
                    frame.count--
                    if (frame.count <= 0) {
                        stack.removeAt(idx)
                    }
                    if (stack.isEmpty()) {
                        locks.remove(serial)
                    }
                    anyChanged = true
                }
            }
            if (anyChanged) {
                released.signalAll()
            }
        }

        companion object {
            /** System or suite property overriding the device lock wait timeout in milliseconds. */
            const val PROP_DEVICE_LOCK_TIMEOUT_MS = "androidx.test.backup.device.lock.timeoutMs"

            /** Default maximum wait for a method-level device lock (10 minutes). */
            const val DEFAULT_TIMEOUT_MS = 600_000L

            private val logger = Logger.getLogger(DeviceSerialLockManager::class.java.name)

            internal fun resolveConfiguredTimeoutMs(suiteProperties: Properties? = null): Long? {
                val raw =
                    BackupReportKeys.readProperty(suiteProperties, PROP_DEVICE_LOCK_TIMEOUT_MS)
                        ?.trim() ?: return null
                val parsed = raw.toLongOrNull()
                if (parsed != null && parsed > 0L) {
                    return parsed
                }
                logger.warning(
                    "Ignoring invalid $PROP_DEVICE_LOCK_TIMEOUT_MS value '$raw'; " +
                        "using default ${DEFAULT_TIMEOUT_MS}ms."
                )
                return null
            }

            internal fun resolveTimeoutMs(suiteProperties: Properties? = null): Long =
                resolveConfiguredTimeoutMs(suiteProperties) ?: DEFAULT_TIMEOUT_MS
        }
    }

    /** Configuration constants and system property keys for device resolution and setup. */
    private companion object {
        /** Store namespace for the state that this extension keeps in extension contexts. */
        private val NAMESPACE =
            ExtensionContext.Namespace.create(BackupRestoreExtension::class.java)

        /** Store key of the [StandaloneSession] that all extensions in a test run share. */
        private const val STANDALONE_SESSION_KEY = "standaloneSession"

        /** Store key of the [RestoreCredentialWindowTracker] shared across a test run. */
        private const val RESTORE_WINDOW_TRACKER_KEY = "restoreWindowTracker"

        /** Store key of the [BackupCoverageSession] shared across a test run. */
        private const val COVERAGE_SESSION_KEY = "coverageSession"

        /** Store key of the directory for device logs that all extensions in a test run share. */
        private const val DEVICE_LOGS_DIR_KEY = "deviceLogsDir"

        /** Timeout limit for saving the logs of a device after a test ends. */
        private const val DEVICE_LOGS_TIMEOUT_MS = 10000L

        /** Maximum size of a saved per-device logcat file (512 KB). */
        private const val MAX_LOGCAT_BYTES = 512 * 1024

        /** Property specifying a comma-separated list of device serial numbers. */
        private const val PROP_DEVICE_SERIALS = "androidx.test.backup.device.serials"

        /** Property prefix for binding specific serials to test parameters. */
        private const val PROP_DEVICE_SERIAL_PREFIX = "androidx.test.backup.device.serial."

        /** Global property specifying a single fallback device serial number. */
        private const val PROP_DEVICE_SERIAL = "androidx.test.backup.device.serial"

        /** Property specifying a comma-separated list of device API levels. */
        private const val PROP_DEVICE_APIS = "androidx.test.backup.device.apis"

        /** Global property specifying a fallback device API level. */
        private const val PROP_DEVICE_API = "androidx.test.backup.device.api"

        /** Test suite input with the comma-separated serial numbers selected by AGP. */
        private const val PROP_AGP_SERIAL_IDS = "com.android.junit.engine.serial.ids"

        /** Resolution source label for a literal `@Device(serial = ...)` annotation. */
        private const val SOURCE_ANNOTATION_SERIAL = "@Device(serial)"

        /** Resolution source label for automatic device selection. */
        private const val SOURCE_AUTOMATIC = "automatic"

        /** Test suite input with the APK files of the tested app. */
        private const val PROP_TESTED_APKS = "com.android.agp.test.TESTED_APKS"

        /** Test suite input with the APK files of the test app. */
        private const val PROP_TEST_APKS = "com.android.agp.test.TEST_APKS"

        /** Timeout limit for discovering connected devices via ADB. */
        private const val ADB_TIMEOUT_MS = 30000L

        /** Minimum Android API level required for backup/restore capability (Android 12). */
        private const val MIN_REQUIRED_API = 31

        private val fallbackLogCounter = AtomicLong()

        private val sharedDeviceLockManager = DeviceSerialLockManager()

        /**
         * Returns whether [parameter] is a [BackupRestoreController], which this extension
         * resolves.
         */
        private fun isController(parameter: Parameter): Boolean =
            parameter.type == BackupRestoreController::class.java
    }
}
