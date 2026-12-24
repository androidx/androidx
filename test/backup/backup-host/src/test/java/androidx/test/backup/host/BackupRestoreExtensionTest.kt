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

import androidx.test.backup.host.BackupRestoreExtension.DeviceRequest
import androidx.test.backup.host.BackupRestoreExtension.DeviceSerialLockManager
import androidx.test.backup.host.BackupRestoreExtension.OnlineDevice
import androidx.test.backup.host.BackupRestoreExtension.UnavailableDevice
import com.android.adblib.AdbSession
import com.android.adblib.ConnectedDevice
import com.android.adblib.ConnectedDeviceList
import com.android.adblib.ConnectedDevicesTracker
import com.android.adblib.DeviceInfo
import com.android.adblib.DeviceState
import com.android.adblib.ShellCommandOutput
import com.android.adblib.StateFlowStatus
import com.android.adblib.connectedDevicesTracker
import java.io.File
import java.io.IOException
import java.lang.reflect.Method
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.Optional
import java.util.Properties
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Function
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ExtensionContext.Store.CloseableResource
import org.junit.jupiter.api.extension.ParameterContext
import org.junit.jupiter.api.function.ThrowingConsumer
import org.junit.platform.commons.PreconditionViolationException
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.any
import org.mockito.Mockito.anyMap
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.opentest4j.TestAbortedException

class BackupRestoreExtensionTest {

    @Suppress("UNUSED_PARAMETER")
    private fun dummyMethod(device: BackupRestoreController, other: String) {}

    @Suppress("UNUSED_PARAMETER")
    private fun migrationMethod(
        source: BackupRestoreController,
        dir: Path,
        target: BackupRestoreController,
    ) {}

    @Suppress("UNUSED_PARAMETER")
    private fun deviceAfterDirMethod(dir: Path, device: BackupRestoreController) {}

    @Suppress("UNUSED_PARAMETER")
    private fun rolesMethod(
        @Device(role = "source") source: BackupRestoreController,
        dir: Path,
        @Device(role = "target") target: BackupRestoreController,
    ) {}

    @Suppress("UNUSED_PARAMETER")
    private fun apiRangeMethod(
        @Device(minApi = 34) newer: BackupRestoreController,
        @Device(maxApi = 33) older: BackupRestoreController,
    ) {}

    @Suppress("UNUSED_PARAMETER")
    private fun apiOutsideRangeMethod(
        @Device(api = 33, minApi = 34) device: BackupRestoreController
    ) {}

    @Suppress("UNUSED_PARAMETER")
    private fun invertedRangeMethod(
        @Device(role = "target", minApi = 35, maxApi = 33) device: BackupRestoreController
    ) {}

    @Suppress("UNUSED_PARAMETER")
    private fun negativeApiMethod(@Device(minApi = -1) device: BackupRestoreController) {}

    @Suppress("UNUSED_PARAMETER")
    private fun explicitSerialMethod(
        @Device(serial = "emulator-5560") device: BackupRestoreController
    ) {}

    @Suppress("UNUSED_PARAMETER")
    private fun singleSourceRoleMethod(@Device(role = "source") source: BackupRestoreController) {}

    @Isolation(IsolationPolicy.MANUAL) private fun manuallyIsolatedMethod() {}

    @Isolation(IsolationPolicy.AUTOMATIC) class AutomaticallyIsolatedTestClass

    @BackupRestoreConfig(applicationId = "com.example.outer")
    @Isolation(IsolationPolicy.MANUAL)
    class ConfiguredTestClass {
        inner class NestedTestClass

        @BackupRestoreConfig(applicationId = "com.example.nested")
        inner class ConfiguredNestedTestClass

        @BackupRestoreConfig(testApplicationId = "com.example.nested.tests")
        inner class TestApkOnlyNestedTestClass

        class StaticNestedClass
    }

    class UnconfiguredTestClass

    @BackupRestoreConfig class DefaultConfiguredTestClass

    @BackupRestoreConfig(applicationId = "com.example.app", testApplicationId = "com.example.tests")
    class TestApkConfiguredTestClass {
        inner class NestedTestClass

        @BackupRestoreConfig(applicationId = "com.example.nested")
        inner class AppOnlyNestedTestClass {
            inner class DeeperTestClass
        }

        @BackupRestoreConfig(
            applicationId = "com.example.nested",
            testApplicationId = "com.example.nested.tests",
        )
        inner class FullyConfiguredNestedTestClass
    }

    @BackupRestoreConfig(applicationId = PACKAGE)
    class ConstructorInjectedTestClass(val controller: BackupRestoreController)

    @get:Rule val tempFolder = TemporaryFolder()

    private val rootStore = FakeStore()
    private val stores = mutableListOf(rootStore)
    private val context = contextWithRootStore(rootStore)
    private val device = FakeAdbDevice()

    /** The base APK paths of the packages installed on [device], by package name. */
    private val installedPackages = mutableMapOf<String, String>()

    @After
    fun tearDown() {
        stores.asReversed().forEach { it.closeAll() }
        rootStore.storedValues.filterIsInstance<Path>().forEach {
            it.toFile().deleteRecursively()
        }
        ActiveCaptureContext.clearCurrentThread()
        assertEquals(0, HostLogManager.activeCollectorCountForTesting())
        assertFalse(HostLogManager.hasAttachedHandlersForTesting())
    }

    @Test
    fun testSupportsParameter() {
        val extension = BackupRestoreExtension()
        val mockParameterContext = mock(ParameterContext::class.java)
        val mockExtensionContext = mock(ExtensionContext::class.java)

        val method =
            BackupRestoreExtensionTest::class
                .java
                .getDeclaredMethod(
                    "dummyMethod",
                    BackupRestoreController::class.java,
                    String::class.java,
                )
        val parameters = method.parameters
        val deviceParameter = parameters[0]
        val otherParameter = parameters[1]

        // Test when parameter is BackupRestoreController
        `when`(mockParameterContext.parameter).thenReturn(deviceParameter)
        assertTrue(extension.supportsParameter(mockParameterContext, mockExtensionContext))

        // Test when parameter is something else
        `when`(mockParameterContext.parameter).thenReturn(otherParameter)
        assertFalse(extension.supportsParameter(mockParameterContext, mockExtensionContext))
    }

    @Test
    fun controllersSeparatedByAnotherParameterGetConsecutiveDevices() {
        val method =
            BackupRestoreExtensionTest::class
                .java
                .getDeclaredMethod(
                    "migrationMethod",
                    BackupRestoreController::class.java,
                    Path::class.java,
                    BackupRestoreController::class.java,
                )
        val extension = BackupRestoreExtension()

        assertEquals(0, extension.deviceIndexOf(parameterContext(method, 0)))
        assertEquals(1, extension.deviceIndexOf(parameterContext(method, 2)))
    }

    @Test
    fun aControllerAfterAnotherParameterGetsTheFirstDevice() {
        val method =
            BackupRestoreExtensionTest::class
                .java
                .getDeclaredMethod(
                    "deviceAfterDirMethod",
                    Path::class.java,
                    BackupRestoreController::class.java,
                )

        assertEquals(0, BackupRestoreExtension().deviceIndexOf(parameterContext(method, 1)))
    }

    @Test
    fun aNestedTestClassTakesTheAnnotationsOfItsEnclosingClass() {
        val extension = BackupRestoreExtension()
        val nested = ConfiguredTestClass.NestedTestClass::class.java

        assertEquals(
            "com.example.outer",
            extension.findClassAnnotation(nested, BackupRestoreConfig::class.java)?.applicationId,
        )
        assertEquals(
            IsolationPolicy.MANUAL,
            extension.findClassAnnotation(nested, Isolation::class.java)?.value,
        )
    }

    @Test
    fun aNestedTestClassCanDeclareItsOwnAnnotation() {
        val nested = ConfiguredTestClass.ConfiguredNestedTestClass::class.java

        assertEquals(
            "com.example.nested",
            BackupRestoreExtension()
                .findClassAnnotation(nested, BackupRestoreConfig::class.java)
                ?.applicationId,
        )
    }

    @Test
    fun aStaticNestedClassDoesNotTakeTheAnnotationsOfItsEnclosingClass() {
        val nested = ConfiguredTestClass.StaticNestedClass::class.java

        assertNull(BackupRestoreExtension().findClassAnnotation(nested, Isolation::class.java))
    }

    /**
     * JUnit resolves the parameters of a test class constructor and of a `@BeforeAll` method in the
     * context of the class, which has no test method.
     */
    @Test
    fun aControllerOutsideOfATestMethodTakesTheIsolationOfItsClass() {
        val extension = BackupRestoreExtension()

        assertEquals(
            IsolationPolicy.MANUAL,
            extension.isolationPolicyFor(classContext(ConfiguredTestClass::class.java)),
        )
        assertEquals(
            IsolationPolicy.AUTOMATIC,
            extension.isolationPolicyFor(classContext(UnconfiguredTestClass::class.java)),
        )
    }

    /** The two annotations disagree, and the one of the method is not the default. */
    @Test
    fun theIsolationOfATestMethodTakesPrecedenceOverThatOfItsClass() {
        val method =
            BackupRestoreExtensionTest::class.java.getDeclaredMethod("manuallyIsolatedMethod")
        val context = classContext(AutomaticallyIsolatedTestClass::class.java)
        `when`(context.testMethod).thenReturn(Optional.of(method))

        assertEquals(IsolationPolicy.MANUAL, BackupRestoreExtension().isolationPolicyFor(context))
    }

    @Test
    fun aTestClassWithoutConfigurationTargetsTheTestedApp() {
        val extension = BackupRestoreExtension()
        val suiteFile = suitePropertiesFile(TESTED_APPLICATION_ID to "com.example.tested")
        val suiteProperties = extension.suiteProperties(suiteFile.path)

        assertEquals(
            "com.example.tested",
            extension.applicationIdFor(UnconfiguredTestClass::class.java, suiteProperties),
        )
        assertEquals(
            "com.example.tested",
            extension.applicationIdFor(DefaultConfiguredTestClass::class.java, suiteProperties),
        )
    }

    @Test
    fun theConfiguredApplicationIdTakesPrecedenceOverTheTestedApp() {
        val extension = BackupRestoreExtension()
        val suiteFile = suitePropertiesFile(TESTED_APPLICATION_ID to "com.example.tested")
        val suiteProperties = extension.suiteProperties(suiteFile.path)

        assertEquals(
            "com.example.outer",
            extension.applicationIdFor(ConfiguredTestClass::class.java, suiteProperties),
        )
        assertEquals(
            "com.example.outer",
            extension.applicationIdFor(
                ConfiguredTestClass.NestedTestClass::class.java,
                suiteProperties,
            ),
        )
        assertEquals(
            "com.example.outer",
            extension.applicationIdFor(
                ConfiguredTestClass.TestApkOnlyNestedTestClass::class.java,
                suiteProperties,
            ),
        )
    }

    @Test
    fun theTestedAppCanComeFromASystemProperty() {
        val previous = System.setProperty(TESTED_APPLICATION_ID, "com.example.property")
        try {
            assertEquals(
                "com.example.property",
                BackupRestoreExtension()
                    .applicationIdFor(UnconfiguredTestClass::class.java, Properties()),
            )
        } finally {
            if (previous == null) {
                System.clearProperty(TESTED_APPLICATION_ID)
            } else {
                System.setProperty(TESTED_APPLICATION_ID, previous)
            }
        }
    }

    @Test
    fun aTestClassWithoutConfigurationOutsideOfATestSuiteFails() {
        val extension = BackupRestoreExtension()
        for (testClass in
            listOf(UnconfiguredTestClass::class.java, DefaultConfiguredTestClass::class.java)) {
            val error =
                assertFailsWith<IllegalStateException> {
                    extension.applicationIdFor(testClass, Properties())
                }

            assertContains(error.message.orEmpty(), testClass.name)
        }
    }

    /** Each test class gets its own extension instance, but they all share one session. */
    @Test
    fun extensionsShareOneSessionUntilTheTestRunEnds() {
        val session = mock(AdbSession::class.java)
        var sessionsCreated = 0
        val createSession = {
            sessionsCreated++
            session
        }
        val first = BackupRestoreExtension(createSession)
        val second = BackupRestoreExtension(createSession)

        assertSame(session, first.sessionFor(context))
        assertSame(session, second.sessionFor(context))
        assertEquals(1, sessionsCreated)
        verify(session, never()).close()

        rootStore.closeAll()

        verify(session).close()
    }

    @Test
    fun aStandaloneSessionThatFailsToCloseDoesNotFailTheTestRun() {
        val session = mock(AdbSession::class.java)
        doThrow(IllegalStateException("Session already closed")).`when`(session).close()
        BackupRestoreExtension { session }.sessionFor(context)

        rootStore.closeAll()

        verify(session).close()
    }

    /** JUnit 5.13 and later close a stored [AutoCloseable], and warn about other resources. */
    @Test
    fun aStandaloneSessionCanBeClosedAsAnAutoCloseable() {
        val session = mock(AdbSession::class.java)
        BackupRestoreExtension { session }.sessionFor(context)

        val stored = rootStore.storedValues.single()
        assertIs<CloseableResource>(stored)
        assertIs<AutoCloseable>(stored).close()

        verify(session).close()
    }

    @Test
    fun aRoleIsBoundToTheDeviceThatItsPropertyNames() =
        withDeviceProperties(
            "$SERIAL_PROPERTY.source" to "emulator-5556",
            "$SERIAL_PROPERTY.target" to "emulator-5554",
            "${SERIAL_PROPERTY}s" to "emulator-5554,emulator-5556",
        ) {
            val extension = BackupRestoreExtension()

            // The binding takes precedence over the order of the parameters.
            assertEquals("emulator-5556", extension.requestedSerial(Device(role = "source"), 0))
            assertEquals("emulator-5554", extension.requestedSerial(Device(role = "target"), 1))
        }

    @Test
    fun aRoleWithoutABindingKeepsTheOrderOfTheParameters() =
        withDeviceProperties("${SERIAL_PROPERTY}s" to "emulator-5554,emulator-5556") {
            val extension = BackupRestoreExtension()

            assertEquals("emulator-5554", extension.requestedSerial(Device(role = "source"), 0))
            assertEquals("emulator-5556", extension.requestedSerial(Device(role = "target"), 1))
            assertEquals("", extension.requestedSerial(Device(role = "other"), 2))
        }

    @Test
    fun theBindingOfTheRoleTakesPrecedenceOverThatOfTheSerial() =
        withDeviceProperties(
            "$SERIAL_PROPERTY.source" to "emulator-5556",
            "$SERIAL_PROPERTY.primary" to "emulator-5554",
        ) {
            assertEquals(
                "emulator-5556",
                BackupRestoreExtension()
                    .requestedSerial(Device(role = "source", serial = "primary"), 0),
            )
        }

    /** A serial can also be a name that a property binds, or else it is a literal serial. */
    @Test
    fun aSerialIsBoundToTheDeviceThatItsPropertyNames() =
        withDeviceProperties("$SERIAL_PROPERTY.target" to "emulator-5556") {
            val extension = BackupRestoreExtension()

            assertEquals("emulator-5556", extension.requestedSerial(Device(serial = "target"), 0))
            assertEquals(
                "emulator-5554",
                extension.requestedSerial(Device(serial = "emulator-5554"), 0),
            )
        }

    @Test
    fun theGlobalSerialAppliesToEveryParameterWithoutABinding() =
        withDeviceProperties(SERIAL_PROPERTY to "emulator-5556") {
            val extension = BackupRestoreExtension()

            assertEquals("emulator-5556", extension.requestedSerial(null, 0))
            assertEquals("emulator-5556", extension.requestedSerial(Device(role = "target"), 1))
        }

    @Test
    fun explicitAnnotationSerialTakesPrecedenceOverPositionalAndGlobalProperties() =
        withDeviceProperties(
            "${SERIAL_PROPERTY}s" to "emulator-5554,emulator-5556",
            SERIAL_PROPERTY to "emulator-5558",
        ) {
            val extension = BackupRestoreExtension()

            val literal = extension.resolveSerial(Device(serial = "emulator-5560"), 0)
            assertEquals("emulator-5560", literal.serialNumber)
            assertEquals("@Device(serial)", literal.source)

            val positional = extension.resolveSerial(Device(role = "source"), 0)
            assertEquals("emulator-5554", positional.serialNumber)
            assertEquals("${SERIAL_PROPERTY}s[0]", positional.source)

            val global = extension.resolveSerial(Device(role = "extra"), 2)
            assertEquals("emulator-5558", global.serialNumber)
            assertEquals(SERIAL_PROPERTY, global.source)
        }

    @Test
    fun resolutionSourceReflectsAllSevenPrecedenceLevels() =
        withDeviceProperties(
            "$SERIAL_PROPERTY.source" to "emulator-5562",
            "$SERIAL_PROPERTY.primary" to "emulator-5560",
            "${SERIAL_PROPERTY}s" to "emulator-5554",
            SERIAL_PROPERTY to "emulator-5556",
        ) {
            val extension = BackupRestoreExtension()
            val agp = listOf("emulator-5558")

            assertEquals(
                "emulator-5562" to "$SERIAL_PROPERTY.source",
                extension.resolveSerial(Device(role = "source", serial = "primary"), 0, agp).let {
                    it.serialNumber to it.source
                },
            )
            assertEquals(
                "emulator-5560" to "$SERIAL_PROPERTY.primary",
                extension.resolveSerial(Device(serial = "primary"), 0, agp).let {
                    it.serialNumber to it.source
                },
            )
            assertEquals(
                "emulator-5564" to "@Device(serial)",
                extension.resolveSerial(Device(serial = "emulator-5564"), 0, agp).let {
                    it.serialNumber to it.source
                },
            )
            assertEquals(
                "emulator-5554" to "${SERIAL_PROPERTY}s[0]",
                extension.resolveSerial(null, 0, agp).let { it.serialNumber to it.source },
            )
            assertEquals(
                "emulator-5556" to SERIAL_PROPERTY,
                extension.resolveSerial(null, 1, agp).let { it.serialNumber to it.source },
            )
        }

    @Test
    fun agpSuitePropertySerialIdsSelectsAmongAgpDevicesWhenNoDeviceSerialPropertyIsSet() =
        withDeviceProperties {
            val extension = BackupRestoreExtension()
            val suiteFile = suitePropertiesFile(AGP_SERIAL_IDS to "$SERIAL_2,$SERIAL_1")
            val suiteProps = extension.suiteProperties(suiteFile.path)

            assertEquals(listOf(SERIAL_2, SERIAL_1), extension.agpSerialIds(suiteProps))

            val singleAgpProps = Properties().apply { setProperty(AGP_SERIAL_IDS, SERIAL_2) }
            val singleMethod = controllerMethod("apiRangeMethod", 2)
            val requests = extension.deviceRequestsOf(singleMethod, suiteProps)
            // Respects API filters within the AGP serial pool.
            assertEquals(
                listOf(SERIAL_1, SERIAL_2),
                extension.assignDevices(
                    requests,
                    listOf(
                        OnlineDevice(SERIAL_1, 35),
                        OnlineDevice(SERIAL_2, 33),
                        OnlineDevice("emulator-5558", 35),
                    ),
                ),
            )
            // Preserves AGP list order when two devices match equally, never escaping to unselected
            // devices.
            val unannotated =
                extension.deviceRequestsOf(
                    BackupRestoreExtensionTest::class
                        .java
                        .getDeclaredMethod(
                            "migrationMethod",
                            BackupRestoreController::class.java,
                            Path::class.java,
                            BackupRestoreController::class.java,
                        ),
                    suiteProps,
                )
            assertEquals(
                listOf(SERIAL_2, SERIAL_1),
                extension.assignDevices(
                    unannotated,
                    listOf(
                        OnlineDevice("emulator-5550", 34),
                        OnlineDevice(SERIAL_1, 34),
                        OnlineDevice(SERIAL_2, 34),
                    ),
                ),
            )
            // Single AGP serial restricts all unbound parameters to that serial.
            val singleRequests =
                extension.deviceRequestsOf(
                    BackupRestoreExtensionTest::class
                        .java
                        .getDeclaredMethod(
                            "migrationMethod",
                            BackupRestoreController::class.java,
                            Path::class.java,
                            BackupRestoreController::class.java,
                        ),
                    singleAgpProps,
                )
            assertEquals(
                listOf(SERIAL_2, SERIAL_2),
                extension.assignDevices(
                    singleRequests,
                    listOf(OnlineDevice(SERIAL_1, 34), OnlineDevice(SERIAL_2, 34)),
                ),
            )
            // Offline/missing AGP serial fails rather than escaping to an unselected online device.
            val missingAgpProps =
                Properties().apply { setProperty(AGP_SERIAL_IDS, "emulator-5599") }
            val missingRequests =
                extension.deviceRequestsOf(
                    controllerMethod("singleSourceRoleMethod", 1),
                    missingAgpProps,
                )
            assertEquals(
                listOf(null),
                extension.assignDevices(missingRequests, listOf(OnlineDevice(SERIAL_1, 34))),
            )
        }

    @Test
    fun deviceSerialPropertyOverridesAgpSuitePropertySerialIds() =
        withDeviceProperties(SERIAL_PROPERTY to SERIAL_1) {
            val extension = BackupRestoreExtension()
            val suiteProps =
                extension.suiteProperties(suitePropertiesFile(AGP_SERIAL_IDS to SERIAL_2).path)
            val requests =
                extension.deviceRequestsOf(
                    controllerMethod("singleSourceRoleMethod", 1),
                    suiteProps,
                )

            assertEquals(listOf(DeviceRequest(SERIAL_1, 0)), requests)
            assertEquals(
                listOf(SERIAL_1),
                extension.assignDevices(
                    requests,
                    listOf(OnlineDevice(SERIAL_1, 34), OnlineDevice(SERIAL_2, 34)),
                ),
            )
        }

    @Test
    fun theApiLevelsAreAssignedInTheOrderOfTheParameters() =
        withDeviceProperties("$DEVICE_PROPERTY.apis" to "34,35") {
            val extension = BackupRestoreExtension()

            assertEquals(34, extension.requestedApi(null, 0))
            assertEquals(35, extension.requestedApi(Device(api = 31), 1))
            assertEquals(31, extension.requestedApi(Device(api = 31), 2))
        }

    @Test
    fun theControllerParametersGetTheOnlineDevicesInTheOrderOfTheirSerialNumbers() {
        assertEquals(
            listOf(SERIAL_1, SERIAL_2),
            BackupRestoreExtension()
                .assignDevices(
                    listOf(DeviceRequest("", 0), DeviceRequest("", 0)),
                    listOf(OnlineDevice(SERIAL_2, 34), OnlineDevice(SERIAL_1, 34)),
                ),
        )
    }

    @Test
    fun aDeviceThatAParameterAsksForIsNotAssignedToAnotherParameter() {
        val extension = BackupRestoreExtension()
        val devices = listOf(OnlineDevice(SERIAL_1, 34), OnlineDevice(SERIAL_2, 34))

        assertEquals(
            listOf(SERIAL_2, SERIAL_1),
            extension.assignDevices(
                listOf(DeviceRequest(SERIAL_2, 0), DeviceRequest("", 0)),
                devices,
            ),
        )
        assertEquals(
            listOf(SERIAL_2, SERIAL_1),
            extension.assignDevices(
                listOf(DeviceRequest("", 0), DeviceRequest(SERIAL_1, 0)),
                devices,
            ),
        )
    }

    @Test
    fun aParameterDoesNotGetTheDeviceOfAnEarlierParameterWithAnApiLevel() {
        assertEquals(
            listOf(SERIAL_2, SERIAL_1),
            BackupRestoreExtension()
                .assignDevices(
                    listOf(DeviceRequest("", 34), DeviceRequest("", 0)),
                    listOf(OnlineDevice(SERIAL_1, 33), OnlineDevice(SERIAL_2, 34)),
                ),
        )
    }

    /**
     * An earlier parameter moves to another device that it matches, so a later one gets its own.
     */
    @Test
    fun parametersWithOverlappingApiLevelRangesGetDevicesOfTheirOwn() {
        assertEquals(
            listOf(SERIAL_2, SERIAL_1),
            BackupRestoreExtension()
                .assignDevices(
                    listOf(DeviceRequest("", 0, minApi = 33), DeviceRequest("", 0, minApi = 35)),
                    listOf(OnlineDevice(SERIAL_1, 35), OnlineDevice(SERIAL_2, 34)),
                ),
        )
    }

    @Test
    fun parametersShareTheFirstDeviceThatMatchesThemWhenTooFewDevicesMatch() {
        val extension = BackupRestoreExtension()
        val devices = listOf(OnlineDevice(SERIAL_1, 34))

        assertEquals(
            listOf(SERIAL_1, SERIAL_1),
            extension.assignDevices(listOf(DeviceRequest("", 0), DeviceRequest("", 0)), devices),
        )
        assertEquals(
            listOf(SERIAL_1, SERIAL_1),
            extension.assignDevices(
                listOf(DeviceRequest(SERIAL_1, 0), DeviceRequest("", 0)),
                devices,
            ),
        )
    }

    @Test
    fun aParameterThatNoOnlineDeviceMatchesGetsNoDevice() {
        assertEquals(
            listOf(null, null, null, SERIAL_1),
            BackupRestoreExtension()
                .assignDevices(
                    listOf(
                        DeviceRequest(SERIAL_2, 0),
                        DeviceRequest("", 35),
                        DeviceRequest(SERIAL_1, 35),
                        DeviceRequest("", 0),
                    ),
                    listOf(OnlineDevice(SERIAL_1, 34)),
                ),
        )
    }

    @Test
    fun theMessageForAParameterThatNoDeviceMatchesNamesItsRequestAndRole() {
        val extension = BackupRestoreExtension()
        val devices = listOf(OnlineDevice(SERIAL_1, 34), OnlineDevice(SERIAL_2, 33))

        assertEquals(
            "Could not find any online devices matching requirements: API=0, " +
                "Serial='emulator-5558' (role 'target'). " +
                "Available devices: [emulator-5554 (API 34), emulator-5556 (API 33)]",
            extension.noMatchingDeviceMessage(DeviceRequest("emulator-5558", 0), "target", devices),
        )
        assertEquals(
            "Could not find any online devices matching requirements: API=35, Serial=''. " +
                "Available devices: [emulator-5554 (API 34), emulator-5556 (API 33)]",
            extension.noMatchingDeviceMessage(DeviceRequest("", 35), "", devices),
        )
        assertEquals(
            "Could not find any online devices matching requirements: API=0, minApi=35, " +
                "maxApi=36, Serial=''. " +
                "Available devices: [emulator-5554 (API 34), emulator-5556 (API 33)]",
            extension.noMatchingDeviceMessage(DeviceRequest("", 0, 35, 36), "", devices),
        )
    }

    @Test
    fun noOnlineAndNoMatchingMessagesListUnauthorizedAndOfflineDevicesWithHint() {
        val extension = BackupRestoreExtension()
        val unavailable =
            listOf(
                UnavailableDevice("emulator-5558", "unauthorized"),
                UnavailableDevice("emulator-5560", "offline"),
            )

        val noOnline = extension.noOnlineDevicesMessage(unavailable)
        assertContains(noOnline, "emulator-5558 (unauthorized)")
        assertContains(noOnline, "emulator-5560 (offline)")
        assertContains(noOnline, "USB debugging")

        val noMatch =
            extension.noMatchingDeviceMessage(
                request = DeviceRequest("emulator-5558", 0),
                role = "target",
                devices = listOf(OnlineDevice(SERIAL_1, 34)),
                unavailableDevices = unavailable,
                serialSource = "@Device(serial)",
            )
        assertContains(noMatch, "Serial='emulator-5558'")
        assertContains(noMatch, "androidx.test.backup.device.serial.emulator-5558")
        assertContains(noMatch, "emulator-5558 (unauthorized)")
        assertContains(noMatch, "emulator-5560 (offline)")
    }

    @Test
    fun aParameterGetsADeviceWithinItsApiLevelRange() {
        val extension = BackupRestoreExtension()
        val method =
            BackupRestoreExtensionTest::class
                .java
                .getDeclaredMethod(
                    "apiRangeMethod",
                    BackupRestoreController::class.java,
                    BackupRestoreController::class.java,
                )

        val requests = extension.deviceRequestsOf(method)

        assertEquals(
            listOf(DeviceRequest("", 0, minApi = 34), DeviceRequest("", 0, maxApi = 33)),
            requests,
        )
        assertEquals(
            listOf(SERIAL_2, SERIAL_1),
            extension.assignDevices(
                requests,
                listOf(OnlineDevice(SERIAL_1, 33), OnlineDevice(SERIAL_2, 35)),
            ),
        )
        assertEquals(
            listOf(null),
            extension.assignDevices(
                listOf(DeviceRequest("", 33, minApi = 34)),
                listOf(OnlineDevice(SERIAL_1, 33), OnlineDevice(SERIAL_2, 35)),
            ),
        )
    }

    /**
     * A system property replaces the API level of a parameter, within the range of the parameter.
     */
    @Test
    fun anApiLevelPropertyWithinTheRangeOfAParameterReplacesItsApiLevel() =
        withDeviceProperties("$DEVICE_PROPERTY.apis" to "35,33") {
            assertEquals(
                listOf(DeviceRequest("", 35, minApi = 34), DeviceRequest("", 33, maxApi = 33)),
                BackupRestoreExtension().deviceRequestsOf(controllerMethod("apiRangeMethod", 2)),
            )
        }

    /** CI can't silently run a parameter on a device that its range excludes. */
    @Test
    fun anApiLevelPropertyOutsideTheRangeOfAParameterFailsTheTest() =
        withDeviceProperties("$DEVICE_PROPERTY.api" to "33") {
            val e =
                assertFailsWith<IllegalArgumentException> {
                    BackupRestoreExtension().deviceRequestsOf(controllerMethod("apiRangeMethod", 2))
                }

            assertEquals(
                "The system property androidx.test.backup.device.api asks for API level 33, but " +
                    "the @Device of controller parameter 0 allows only API level 34 or higher. Use " +
                    "an API level in that range, or androidx.test.backup.device.apis for an API " +
                    "level per parameter.",
                e.message,
            )
        }

    /** As for [Device.api], 0 in an API level property means any API level in the range. */
    @Test
    fun anApiLevelPropertyOfZeroAsksForAnyApiLevel() =
        withDeviceProperties("$DEVICE_PROPERTY.apis" to "0,33") {
            assertEquals(
                listOf(DeviceRequest("", 0, minApi = 34), DeviceRequest("", 33, maxApi = 33)),
                BackupRestoreExtension().deviceRequestsOf(controllerMethod("apiRangeMethod", 2)),
            )
        }

    @Test
    fun aDeviceWithValuesThatNoDeviceCanMatchFailsTheTest() {
        val extension = BackupRestoreExtension()
        val messages =
            listOf("apiOutsideRangeMethod", "invertedRangeMethod", "negativeApiMethod").map {
                assertFailsWith<IllegalArgumentException> {
                        extension.deviceRequestsOf(controllerMethod(it, 1))
                    }
                    .message
            }

        assertEquals(
            listOf(
                "The @Device of controller parameter 0 asks for API level 33, but its minApi and " +
                    "maxApi allow only API level 34 or higher.",
                "The @Device of controller parameter 0 (role 'target') sets minApi to 35, above " +
                    "its maxApi of 33.",
                "The @Device of controller parameter 0 sets minApi to -1, but an API level can't " +
                    "be negative.",
            ),
            messages,
        )
    }

    /** Binding one role must not give the device of that role to the other one as well. */
    @Test
    fun aRoleWithoutABindingGetsAnotherDeviceThanABoundRole() =
        withDeviceProperties("$SERIAL_PROPERTY.source" to SERIAL_2) {
            val extension = BackupRestoreExtension()
            val method =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "rolesMethod",
                        BackupRestoreController::class.java,
                        Path::class.java,
                        BackupRestoreController::class.java,
                    )

            val requests = extension.deviceRequestsOf(method)

            assertEquals(listOf(DeviceRequest(SERIAL_2, 0), DeviceRequest("", 0)), requests)
            assertEquals(
                listOf(SERIAL_2, SERIAL_1),
                extension.assignDevices(
                    requests,
                    listOf(OnlineDevice(SERIAL_1, 34), OnlineDevice(SERIAL_2, 34)),
                ),
            )
        }

    @Test
    fun theTestApplicationIdComesFromTheConfigurationOfTheTestClass() {
        val extension = BackupRestoreExtension()

        assertEquals(
            "com.example.tests",
            extension.testApplicationIdFor(TestApkConfiguredTestClass::class.java),
        )
        assertEquals(
            "com.example.tests",
            extension.testApplicationIdFor(TestApkConfiguredTestClass.NestedTestClass::class.java),
        )
        assertEquals(
            "com.example.nested.tests",
            extension.testApplicationIdFor(
                TestApkConfiguredTestClass.FullyConfiguredNestedTestClass::class.java
            ),
        )
        assertEquals(
            "com.example.nested.tests",
            extension.testApplicationIdFor(
                ConfiguredTestClass.TestApkOnlyNestedTestClass::class.java
            ),
        )
        assertNull(extension.testApplicationIdFor(ConfiguredTestClass::class.java))
        assertNull(extension.testApplicationIdFor(UnconfiguredTestClass::class.java))
        assertNull(extension.testApplicationIdFor(DefaultConfiguredTestClass::class.java))
    }

    /** The test APK of an enclosing class was chosen for its app, so it isn't used for another. */
    @Test
    fun theTestApplicationIdOfAnEnclosingClassDoesNotApplyToAnotherApp() {
        val extension = BackupRestoreExtension()

        assertNull(
            extension.testApplicationIdFor(
                TestApkConfiguredTestClass.AppOnlyNestedTestClass::class.java
            )
        )
        assertNull(
            extension.testApplicationIdFor(
                TestApkConfiguredTestClass.AppOnlyNestedTestClass.DeeperTestClass::class.java
            )
        )
    }

    @Test
    fun installOnceInstallsTheApksOnTheFirstResolution() = runBlocking {
        simulatePackageManager()

        BackupRestoreExtension().installOnce(context, controller(), APKS)

        assertEquals(2, pmInstalls())
    }

    /** Every test class has its own extension, and every resolution its own controller. */
    @Test
    fun installOnceDoesNotReinstallTheApksWhileTheAppIsUnchanged() = runBlocking {
        simulatePackageManager()
        val extension = BackupRestoreExtension()
        extension.installOnce(context, controller(), APKS)

        extension.installOnce(context, controller(), APKS)
        BackupRestoreExtension().installOnce(context, controller(), APKS)

        assertEquals(2, pmInstalls())
    }

    @Test
    fun installOnceReinstallsTheApksAfterATestInstalledTheAppAgain() = runBlocking {
        simulatePackageManager()
        val extension = BackupRestoreExtension()
        extension.installOnce(context, controller(), APKS)
        controller().installApk(Path.of("app-v1.apk"))

        extension.installOnce(context, controller(), APKS)

        assertEquals(5, pmInstalls())
    }

    @Test
    fun installOnceReinstallsTheApksAfterATestUninstalledTheApp() = runBlocking {
        simulatePackageManager()
        val extension = BackupRestoreExtension()
        extension.installOnce(context, controller(), APKS)
        installedPackages.remove(PACKAGE)

        extension.installOnce(context, controller(), APKS)

        assertEquals(4, pmInstalls())
    }

    @Test
    fun installOnceReinstallsTheApksAfterATestInstalledTheTestApkAgain() = runBlocking {
        simulatePackageManager()
        val extension = BackupRestoreExtension()
        extension.installOnce(context, controller(), APKS)
        installedPackages[TEST_PACKAGE] = "/data/app/~~other==/$TEST_PACKAGE==/base.apk"

        extension.installOnce(context, controller(), APKS)

        assertEquals(4, pmInstalls())
    }

    @Test
    fun installOnceInstallsOtherApksForTheSameApp() = runBlocking {
        simulatePackageManager()
        val extension = BackupRestoreExtension()
        extension.installOnce(context, controller(), APKS)

        extension.installOnce(context, controller(), listOf(File("app-release.apk")))

        assertEquals(3, pmInstalls())
    }

    @Test
    fun installOnceRunsNoCommandWithoutApks() = runBlocking {
        BackupRestoreExtension().installOnce(context, controller(), emptyList())

        assertEquals(emptyList(), device.commands)
    }

    @Test
    fun apkFilesInListsTheApksAndTheApksInDirectories() {
        val apk = tempFolder.newFile("app.apk")
        val dir = tempFolder.newFolder("test")
        val apkInDir = File(dir, "app-test.apk").apply { createNewFile() }
        File(dir, "output-metadata.json").createNewFile()
        val missing = File(tempFolder.root, "missing.apk")
        val paths = listOf(apk, dir, missing).joinToString(File.pathSeparator)

        assertEquals(listOf(apk, apkInDir), BackupRestoreExtension().apkFilesIn(paths))
        assertEquals(emptyList(), BackupRestoreExtension().apkFilesIn(null))
    }

    @Test
    fun suiteApksListsTheTestedApksThenTheTestApks() {
        val testedApk = tempFolder.newFile("app-debug.apk")
        val testApk = tempFolder.newFile("app-debug-backupTest.apk")
        val extension = BackupRestoreExtension()
        val suiteFile =
            suitePropertiesFile(
                "com.android.agp.test.TEST_APKS" to testApk.path,
                "com.android.agp.test.TESTED_APKS" to testedApk.path,
            )

        assertEquals(
            listOf(testedApk, testApk),
            extension.suiteApks(extension.suiteProperties(suiteFile.path)),
        )
    }

    @Test
    fun testedApksForMatchesOnlyTheSuiteTestedApplication() {
        val testedApk = tempFolder.newFile("app-debug.apk")
        val testApk = tempFolder.newFile("app-debug-backupTest.apk")
        val extension = BackupRestoreExtension()
        val suiteFile =
            suitePropertiesFile(
                TESTED_APPLICATION_ID to PACKAGE,
                "com.android.agp.test.TEST_APKS" to testApk.path,
                "com.android.agp.test.TESTED_APKS" to testedApk.path,
            )
        val props = extension.suiteProperties(suiteFile.path)

        assertEquals(listOf(testedApk.toPath()), extension.testedApksFor(PACKAGE, props))
        assertEquals(emptyList(), extension.testedApksFor("com.example.other", props))
        // The APK files of a suite that doesn't name its tested application may be of any app.
        props.remove(TESTED_APPLICATION_ID)
        assertEquals(emptyList(), extension.testedApksFor(PACKAGE, props))
    }

    @Test
    fun thereAreNoSuitePropertiesOutsideOfATestSuite() {
        val extension = BackupRestoreExtension()

        assertTrue(extension.suiteProperties(null).isEmpty)
        assertTrue(extension.suiteProperties("").isEmpty)
        assertTrue(extension.suiteProperties(File(tempFolder.root, "missing").path).isEmpty)
    }

    @Test
    fun unreadableSuitePropertiesAreIgnored() {
        val suiteFile = tempFolder.newFile("input-parameters.properties")
        suiteFile.writeText("$TESTED_APPLICATION_ID=com.example.tested\nmalformed=\\uXYZW\n")

        assertTrue(BackupRestoreExtension().suiteProperties(suiteFile.path).isEmpty)
    }

    @Test
    fun aTestThatDoesNotFailSavesNoDeviceLogs() = withDeviceProperties {
        val extension = BackupRestoreExtension { device.session }
        for (failure in listOf(null, TestAbortedException("Assumption failed"))) {
            val testClass = childContext(context, CLASS_ID)
            val test = childContext(testClass, TEST_ID, failure)
            extension.beforeAll(testClass)
            extension.track(testClass, controller())
            extension.beforeEach(test)
            extension.track(test, controller())

            extension.afterEach(test)
            extension.afterAll(testClass)
        }

        assertEquals(emptyList(), device.commands)
    }

    /** An extension registered in an instance field gets no callbacks for its test class. */
    @Test
    fun aFailedTestSavesTheLogsOfTheDevicesThatItUsed() = withSuiteSink { sink ->
        stubDeviceLogs("I Backup: restore failed\n")
        val failure = AssertionError("The restored data differs")
        val test =
            childContext(childContext(context, CLASS_ID, suiteSink = sink), TEST_ID, failure, sink)
        val extension = BackupRestoreExtension({ device.session }, sink)
        extension.beforeEach(test)
        extension.track(test, controller())

        extension.afterEach(test)

        val logs = assertNotNull(sink.attachment(TEST_ID, "logcat-$FAKE_SERIAL.txt")).toFile()
        assertEquals("I Backup: restore failed\n", logs.readText())
        assertEquals("Device logs saved to $logs", failure.suppressed.single().toString())
    }

    @Test
    fun aFailedTestFallsBackToTempDirWhenFileAttachmentsUnavailable() = withDeviceProperties {
        stubDeviceLogs("I Backup: standalone fallback log\n")
        val published = LinkedHashMap<String, String>()
        val failure = AssertionError("The restored data differs")
        val testClass = childContext(context, CLASS_ID)
        val test =
            createChildContext(
                parent = testClass,
                uniqueId = TEST_ID,
                stores = stores,
                failureProvider = { failure },
                reportSink = published,
                testClass = ConfiguredTestClass::class.java,
            )
        // Default ReflectiveJunitFilePublisher returns null on JUnit 5.7 (no MediaType class).
        val extension = BackupRestoreExtension { device.session }
        extension.beforeEach(test)
        extension.track(test, controller())

        extension.afterEach(test)

        val notice = failure.suppressed.single().toString()
        assertTrue(notice.startsWith("Device logs saved to "))
        val savedPath = File(notice.removePrefix("Device logs saved to "))
        assertTrue(savedPath.isFile)
        assertEquals("I Backup: standalone fallback log\n", savedPath.readText())
        assertTrue(published.keys.none { it.startsWith(BackupReportKeys.FILE_PREFIX) })
    }

    @Test
    fun reflectiveJunitFilePublisherInvokesPublishFileTargetMethod() {
        val outDir = tempFolder.newFolder("reflective-publish").toPath()
        val parseMethod = FakeJunit512MediaType::class.java.getMethod("parse", String::class.java)
        val publishMethod =
            FakeJunit512Context::class
                .java
                .getMethod(
                    "publishFile",
                    String::class.java,
                    FakeJunit512MediaType::class.java,
                    ThrowingConsumer::class.java,
                )
        val fakeCtx = FakeJunit512Context(outDir)

        val written =
            ReflectiveJunitFilePublisher.invokePublishFile(
                target = fakeCtx,
                parseMediaType = parseMethod,
                publishFile = publishMethod,
                fileName = "host-log.txt",
                mediaType = TestExecutionCapture.MEDIA_TYPE_TEXT_UTF8,
            ) { path ->
                Files.write(path, "hello attachment".toByteArray(Charsets.UTF_8))
            }
        assertNotNull(written)
        assertEquals("hello attachment", Files.readAllBytes(written).toString(Charsets.UTF_8))
        assertEquals(TestExecutionCapture.MEDIA_TYPE_TEXT_UTF8, fakeCtx.lastMediaType?.value)

        // Target exceptions unwrap InvocationTargetException cleanly.
        assertFailsWith<IOException> {
            ReflectiveJunitFilePublisher.invokePublishFile(
                target = fakeCtx,
                parseMediaType = parseMethod,
                publishFile = publishMethod,
                fileName = "broken.txt",
                mediaType = TestExecutionCapture.MEDIA_TYPE_TEXT_UTF8,
            ) {
                throw IOException("disk full")
            }
        }
    }

    @Test
    fun reflectiveJunitFilePublisherPrefersApiMediaTypeWithExtensionFallback() {
        assertEquals(
            listOf(
                "org.junit.jupiter.api.MediaType",
                "org.junit.jupiter.api.extension.MediaType",
            ),
            ReflectiveJunitFilePublisher.MEDIA_TYPE_CLASS_NAMES,
        )

        val primaryBinding =
            ReflectiveJunitFilePublisher.resolveBinding(
                targetClass = FakeJunit512Context::class.java,
                mediaTypeClassNames =
                    listOf(
                        FakePrimaryMediaType::class.java.name,
                        FakeJunit512MediaType::class.java.name,
                    ),
            )
        assertNotNull(primaryBinding)
        assertEquals(FakePrimaryMediaType::class.java, primaryBinding.parseMediaType.declaringClass)

        val fallbackBinding =
            ReflectiveJunitFilePublisher.resolveBinding(
                targetClass = FakeJunit512Context::class.java,
                mediaTypeClassNames =
                    listOf(
                        "org.junit.jupiter.api.MissingMediaType",
                        FakeJunit512MediaType::class.java.name,
                    ),
            )
        assertNotNull(fallbackBinding)
        assertEquals(
            FakeJunit512MediaType::class.java,
            fallbackBinding.parseMediaType.declaringClass,
        )

        assertNull(
            ReflectiveJunitFilePublisher.resolveBinding(
                targetClass = FakeJunit512Context::class.java,
                mediaTypeClassNames = listOf("org.junit.jupiter.api.MissingMediaType"),
            )
        )
    }

    @Test
    fun aFailedTestSavesTheLogsOfTheDevicesThatItsClassShares() = withSuiteSink { sink ->
        stubDeviceLogs("I Backup: restore failed\n")
        val failure = AssertionError("The restored data differs")
        val testClass = childContext(context, CLASS_ID, suiteSink = sink)
        val test = childContext(testClass, TEST_ID, failure, suiteSink = sink)
        val extension = BackupRestoreExtension({ device.session }, sink)
        extension.beforeAll(testClass)
        extension.track(testClass, controller())
        extension.beforeEach(test)
        extension.track(test, controller())

        extension.afterEach(test)
        extension.afterAll(testClass)

        assertEquals(1, device.commands.count { it.startsWith("logcat ") })
        val logs = assertNotNull(sink.attachment(TEST_ID, "logcat-$FAKE_SERIAL.txt")).toFile()
        assertEquals("Device logs saved to $logs", failure.suppressed.single().toString())
    }

    @Test
    fun aFailedTestClassSavesTheLogsOfItsDevices() = withSuiteSink { sink ->
        stubDeviceLogs("I Backup: restore failed\n")
        val failure = IllegalStateException("No online Android devices")
        val testClass = childContext(context, CLASS_ID, failure, suiteSink = sink)
        val extension = BackupRestoreExtension({ device.session }, sink)
        extension.beforeAll(testClass)
        extension.track(testClass, controller())

        extension.afterAll(testClass)

        val logs = assertNotNull(sink.attachment(CLASS_ID, "logcat-$FAKE_SERIAL.txt")).toFile()
        assertEquals("I Backup: restore failed\n", logs.readText())
        assertEquals("Device logs saved to $logs", failure.suppressed.single().toString())
    }

    @Test
    fun aFailedTestSavesNoDeviceLogsWhenTheyAreTurnedOff() =
        withDeviceProperties("$DEVICE_PROPERTY.logs.enabled" to "false") {
            val failure = AssertionError("The restored data differs")
            val test = childContext(childContext(context, CLASS_ID), TEST_ID, failure)
            val extension = BackupRestoreExtension { device.session }
            extension.beforeEach(test)
            extension.track(test, controller())

            extension.afterEach(test)

            assertEquals(emptyList(), device.commands)
            assertEquals(0, failure.suppressed.size)
        }

    @Test
    fun aFailureToSaveDeviceLogsKeepsTheFailureOfTheTest() = withSuiteSink { sink ->
        // The device prints no time for `date`, so its logs can't be read.
        val failure = AssertionError("The restored data differs")
        val test =
            childContext(childContext(context, CLASS_ID, suiteSink = sink), TEST_ID, failure, sink)
        val extension = BackupRestoreExtension({ device.session }, sink)
        extension.beforeEach(test)
        extension.track(test, controller())

        extension.afterEach(test)

        assertEquals(listOf("date +%s"), device.commands)
        assertEquals(0, failure.suppressed.size)
    }

    @Test
    fun resolveParameterResolvesControllerAndRecordsPrepareStep() = withSuiteSink { sink ->
        device.stubOnlineDevices(FAKE_SERIAL to 34)
        device.stubReadonlyProperties(mapOf("ro.product.model" to "Pixel 8"))
        device.onShell { cmd ->
            when (cmd) {
                "pm clear com.example.outer" -> shellOutput("Success\n")
                else -> null
            }
        }
        val extension = BackupRestoreExtension({ device.session }, sink)
        val testClass = childContext(context, CLASS_ID, suiteSink = sink)
        val test =
            childContext(
                testClass,
                TEST_ID,
                suiteSink = sink,
                testClass = AutomaticallyIsolatedConfiguredClass::class.java,
            )
        val method =
            BackupRestoreExtensionTest::class
                .java
                .getDeclaredMethod(
                    "dummyMethod",
                    BackupRestoreController::class.java,
                    String::class.java,
                )
        extension.beforeAll(testClass)
        extension.beforeEach(test)

        val resolved = extension.resolveParameter(parameterContext(method, 0), test)
        assertIs<BackupRestoreControllerImpl>(resolved)
        assertEquals(FAKE_SERIAL, resolved.serialNumber)
        assertEquals(34, resolved.apiLevel)
        assertEquals("com.example.outer", resolved.applicationId)
        assertContains(device.commands, "getprop sys.boot_completed")
        assertContains(device.commands, "pm clear com.example.outer")
        assertTrue(device.commands.none { it.startsWith("getprop ro.") })

        extension.afterEach(test)
        extension.afterAll(testClass)

        val record = sink.recordOf(test)
        assertEquals(1, record.steps.size)
        assertNull(record.steps.single().n)
        assertEquals("Prepare", record.steps.single().name)
        assertEquals("PASSED", record.steps.single().status)
    }

    @Test
    fun resolveParameterWaitsForBootCompletedAndRegrantsPermissionsOnAutomaticIsolation() =
        withSuiteSink { sink ->
            var bootPolls = 0
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                when (cmd) {
                    "getprop sys.boot_completed" ->
                        if (++bootPolls == 1) shellOutput("0\n") else shellOutput("1\n")
                    "dumpsys package com.example.outer" ->
                        shellOutput(
                            packageDump(
                                "com.example.outer",
                                stopped = false,
                                runtimePermissions =
                                    listOf(
                                        "android.permission.POST_NOTIFICATIONS: granted=true, " +
                                            "flags=[ USER_SET ]"
                                    ),
                            )
                        )
                    "pm clear com.example.outer" -> shellOutput("Success\n")
                    else -> null
                }
            }
            val extension = BackupRestoreExtension({ device.session }, sink)
            val testClass = childContext(context, CLASS_ID, suiteSink = sink)
            val test =
                childContext(
                    testClass,
                    TEST_ID,
                    suiteSink = sink,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            val method =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            extension.beforeAll(testClass)
            extension.beforeEach(test)

            extension.resolveParameter(parameterContext(method, 0), test)

            assertEquals(2, bootPolls)
            val clearIndex = device.commands.indexOf("pm clear com.example.outer")
            val grantIndex =
                device.commands.indexOf(
                    "pm grant com.example.outer android.permission.POST_NOTIFICATIONS"
                )
            assertTrue(clearIndex > 0 && grantIndex > clearIndex, "${device.commands}")
            assertSame(
                extension.restoreWindowTrackerFor(test),
                extension.restoreWindowTrackerFor(testClass),
            )

            extension.afterEach(test)
            extension.afterAll(testClass)
        }

    /** The controller of the app that the suite tests gets its APK files, to reinstall it with. */
    @Test
    fun resolveParameterGivesTheControllerTheApksOfTheTestedApp() = withSuiteSink { sink ->
        device.stubOnlineDevices(FAKE_SERIAL to 34)
        device.onShell { command ->
            if (command.startsWith("pm clear ") || command.startsWith("pm install ")) {
                shellOutput("Success\n")
            } else {
                null
            }
        }
        val suiteFile =
            suitePropertiesFile(
                TESTED_APPLICATION_ID to "com.example.outer",
                "com.android.agp.test.TESTED_APKS" to tempFolder.newFile("app-debug.apk").path,
            )
        val extension = BackupRestoreExtension({ device.session }, sink, { suiteFile.path })
        val testClass = childContext(context, CLASS_ID, suiteSink = sink)
        val test =
            childContext(
                testClass,
                TEST_ID,
                suiteSink = sink,
                testClass = AutomaticallyIsolatedConfiguredClass::class.java,
            )
        val method =
            BackupRestoreExtensionTest::class
                .java
                .getDeclaredMethod(
                    "dummyMethod",
                    BackupRestoreController::class.java,
                    String::class.java,
                )
        extension.beforeAll(testClass)
        extension.beforeEach(test)

        val controller =
            extension.resolveParameter(parameterContext(method, 0), test) as BackupRestoreController
        val installs = pmInstalls()
        runBlocking { controller.reinstallApp() }

        assertEquals(installs + 1, pmInstalls())
        extension.afterEach(test)
        extension.afterAll(testClass)
    }

    @Test
    fun resolveParameterPreconditionFailureRestoresParentThreadBinding() = withDeviceProperties {
        val extension = BackupRestoreExtension { device.session }
        val testClass = childContext(context, CLASS_ID)
        extension.beforeAll(testClass)
        val classBoundCapture = ActiveCaptureContext.currentThreadBound()

        // Device running API 30 fails MIN_REQUIRED_API (31) during constructor injection.
        device.stubOnlineDevices(FAKE_SERIAL to 30)
        val published = LinkedHashMap<String, String>()
        val test =
            createChildContext(
                parent = testClass,
                uniqueId = TEST_ID,
                stores = stores,
                reportSink = published,
                testClass = ConstructorInjectedTestClass::class.java,
            )
        val ctor = ConstructorInjectedTestClass::class.java.declaredConstructors.single()
        val paramCtx = mock(ParameterContext::class.java)
        `when`(paramCtx.parameter).thenReturn(ctor.parameters[0])
        `when`(paramCtx.index).thenReturn(0)

        assertFailsWith<IllegalStateException> { extension.resolveParameter(paramCtx, test) }

        assertEquals(
            BackupErrorCode.UNSUPPORTED_API_LEVEL.name,
            published[BackupReportKeys.ERROR_CODE],
        )
        assertSame(classBoundCapture, ActiveCaptureContext.currentThreadBound())
        extension.afterAll(testClass)
    }

    @Test
    fun resolveParameterFailsFastWhenCurrentUserIsNotSystemUser() = withDeviceProperties {
        val lockManager = DeviceSerialLockManager()
        device.stubOnlineDevices(FAKE_SERIAL to 34)
        device.onShell { cmd ->
            when (cmd) {
                "am get-current-user" -> shellOutput("10\n")
                else -> null
            }
        }
        val published = LinkedHashMap<String, String>()
        val extension = BackupRestoreExtension({ device.session }, deviceLockManager = lockManager)
        val testClass = childContext(context, CLASS_ID)
        val test =
            createChildContext(
                parent = testClass,
                uniqueId = TEST_ID,
                stores = stores,
                reportSink = published,
                testClass = AutomaticallyIsolatedConfiguredClass::class.java,
            )
        val method =
            BackupRestoreExtensionTest::class
                .java
                .getDeclaredMethod(
                    "dummyMethod",
                    BackupRestoreController::class.java,
                    String::class.java,
                )
        extension.beforeAll(testClass)
        extension.beforeEach(test)

        val err =
            assertFailsWith<IllegalStateException> {
                extension.resolveParameter(parameterContext(method, 0), test)
            }

        assertEquals(
            "Backup tests run as user 10; only the system user (0) is supported. " +
                "Switch to user 0 (adb shell am switch-user 0).",
            err.message,
        )
        assertEquals(BackupErrorCode.UNKNOWN_ERROR.name, published[BackupReportKeys.ERROR_CODE])
        assertEquals(
            BackupExecutionStage.PRECONDITION.name,
            published[BackupReportKeys.FAILURE_STAGE],
        )
        assertTrue(device.commands.none { it.startsWith("pm clear") })
        assertFalse(lockManager.isLocked(FAKE_SERIAL))
        extension.afterEach(test)
        extension.afterAll(testClass)
    }

    @Test
    fun resolveParameterPollsTransientUserUnlockStatesUntilUnlocked() = withSuiteSink { sink ->
        val lockManager = DeviceSerialLockManager()
        var statePolls = 0
        device.stubOnlineDevices(FAKE_SERIAL to 34)
        device.onShell { cmd ->
            when (cmd) {
                "am get-current-user" -> shellOutput("0\n")
                "am get-started-user-state 0" ->
                    when (++statePolls) {
                        1 -> shellOutput("BOOTING\n")
                        2 -> shellOutput("RUNNING_LOCKED\n")
                        3 -> shellOutput("RUNNING_UNLOCKING\n")
                        else -> shellOutput("RUNNING_UNLOCKED\n")
                    }
                "pm clear com.example.outer" -> shellOutput("Success\n")
                else -> null
            }
        }
        val infoLogs = mutableListOf<String>()
        val extLogger = Logger.getLogger(BackupRestoreExtension::class.java.name)
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.level == Level.INFO) infoLogs += record.message.orEmpty()
                }

                override fun flush() {}

                override fun close() {}
            }
        extLogger.addHandler(handler)
        try {
            val extension =
                BackupRestoreExtension(
                    adbSessionProvider = { device.session },
                    fileAttachmentPublisher = sink,
                    deviceLockManager = lockManager,
                    userUnlockTimeoutMs = 2_000L,
                    userUnlockPollIntervalMs = 15L,
                )
            val testClass = childContext(context, CLASS_ID, suiteSink = sink)
            val test =
                createChildContext(
                    parent = testClass,
                    uniqueId = TEST_ID,
                    stores = stores,
                    suiteSink = sink,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            val method =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            extension.beforeAll(testClass)
            extension.beforeEach(test)
            extension.resolveParameter(parameterContext(method, 0), test)
            extension.afterEach(test)
            extension.afterAll(testClass)

            assertEquals(4, statePolls)
            assertTrue(
                infoLogs.any {
                    "Device preflight [$FAKE_SERIAL]:" in it && "userUnlocked=true" in it
                },
                "Expected preflight log with userUnlocked=true, got: $infoLogs",
            )
            assertEquals(true, sink.recordOf(test).actors.single().userUnlocked)
            assertFalse(lockManager.isLocked(FAKE_SERIAL))
        } finally {
            extLogger.removeHandler(handler)
        }
    }

    @Test
    fun resolveParameterFailsWhenUser0RemainsLockedWithContextAwareMessage() =
        withDeviceProperties {
            val lockManager = DeviceSerialLockManager()
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            val method =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            val extension =
                BackupRestoreExtension(
                    adbSessionProvider = { device.session },
                    deviceLockManager = lockManager,
                    userUnlockTimeoutMs = 60L,
                    userUnlockPollIntervalMs = 15L,
                )
            val testClass = childContext(context, CLASS_ID)
            extension.beforeAll(testClass)

            fun runLockedCase(
                testId: String,
                userStateOutput: String,
                lockSettingsHandler: () -> ShellCommandOutput,
            ): Pair<IllegalStateException, Map<String, String>> {
                device.onShell { cmd ->
                    when (cmd) {
                        "am get-current-user" -> shellOutput("0\n")
                        "am get-started-user-state 0" -> shellOutput("$userStateOutput\n")
                        "dumpsys lock_settings" -> lockSettingsHandler()
                        else -> null
                    }
                }
                val published = LinkedHashMap<String, String>()
                val test =
                    createChildContext(
                        parent = testClass,
                        uniqueId = "$CLASS_ID/[method:$testId()]",
                        stores = stores,
                        reportSink = published,
                        testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                    )
                extension.beforeEach(test)
                val err =
                    assertFailsWith<IllegalStateException> {
                        extension.resolveParameter(parameterContext(method, 0), test)
                    }
                assertFalse(lockManager.isLocked(FAKE_SERIAL))
                extension.afterEach(test)
                return err to published
            }

            // 1. Locked with a secure screen lock set (PIN).
            val (pinErr, pinPublished) =
                runLockedCase("testOne", "RUNNING_LOCKED") {
                    shellOutput("User State:\n  User 0\n    CredentialType: PIN\n")
                }
            assertEquals(
                "Device $FAKE_SERIAL: user 0 is still locked (RUNNING_LOCKED) because a screen " +
                    "lock is set. Unlock the device once after boot.",
                pinErr.message,
            )
            assertEquals(
                BackupErrorCode.UNKNOWN_ERROR.name,
                pinPublished[BackupReportKeys.ERROR_CODE],
            )
            assertTrue(device.commands.none { it.startsWith("pm clear") })

            // 2. Locked (RUNNING_UNLOCKING) with no secure screen lock (NONE).
            val (noLockErr, _) =
                runLockedCase("testTwo", "RUNNING_UNLOCKING") {
                    shellOutput("User State:\n  User 0\n    CredentialType: NONE\n")
                }
            assertEquals(
                "Device $FAKE_SERIAL: user 0 is still locked (RUNNING_UNLOCKING). Unlock the " +
                    "device or wait for boot unlock to finish.",
                noLockErr.message,
            )
            assertFalse("screen lock" in noLockErr.message.orEmpty())

            // 3. Locked with unreadable lock_settings dump.
            val (unreadableErr, _) =
                runLockedCase("dummyMethod", "RUNNING_LOCKED") {
                    throw IOException("lock_settings unavailable")
                }
            assertEquals(
                "Device $FAKE_SERIAL: user 0 is still locked (RUNNING_LOCKED). Unlock the device " +
                    "or wait for boot unlock to finish.",
                unreadableErr.message,
            )
            assertFalse("screen lock" in unreadableErr.message.orEmpty())

            extension.afterAll(testClass)
        }

    @Test
    fun resolveParameterReleasesDeviceLockOnBootWaitAndIsolationFailuresAndPreservesSetupOrder() =
        withDeviceProperties {
            val lockManager = DeviceSerialLockManager()
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            val extension =
                BackupRestoreExtension({ device.session }, deviceLockManager = lockManager)
            val testClass = childContext(context, CLASS_ID)
            val method =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            extension.beforeAll(testClass)

            // 1. Boot-wait failure releases lock immediately before user/preflight/isolation.
            device.onShell { cmd ->
                if (cmd == "getprop sys.boot_completed") throw IOException("device offline")
                else null
            }
            val bootFailTest =
                createChildContext(
                    parent = testClass,
                    uniqueId = "$CLASS_ID/[method:testOne()]",
                    stores = stores,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            extension.beforeEach(bootFailTest)
            assertFailsWith<IOException> {
                extension.resolveParameter(parameterContext(method, 0), bootFailTest)
            }
            assertFalse(lockManager.isLocked(FAKE_SERIAL))
            assertTrue(device.commands.none { it == "am get-current-user" })
            extension.afterEach(bootFailTest)

            // 2. Isolation failure (pm clear fails) releases lock once afterEach finalizes.
            device.onShell { cmd ->
                when (cmd) {
                    "am get-current-user" -> shellOutput("0\n")
                    "am get-started-user-state 0" -> shellOutput("RUNNING_UNLOCKED\n")
                    "pm clear com.example.outer" -> shellOutput(stderr = "Failed\n", exitCode = 1)
                    else -> null
                }
            }
            val isolationFailTest =
                createChildContext(
                    parent = testClass,
                    uniqueId = "$CLASS_ID/[method:testTwo()]",
                    stores = stores,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            extension.beforeEach(isolationFailTest)
            assertFailsWith<IOException> {
                extension.resolveParameter(parameterContext(method, 0), isolationFailTest)
            }
            extension.afterEach(isolationFailTest)
            assertFalse(lockManager.isLocked(FAKE_SERIAL))

            // 3. Healthy resolution runs boot wait -> user/locked -> preflight -> isolation order.
            val freshDevice = FakeAdbDevice(SERIAL_2)
            freshDevice.stubOnlineDevices(SERIAL_2 to 34)
            freshDevice.onShell { cmd ->
                when (cmd) {
                    "am get-current-user" -> shellOutput("0\n")
                    "am get-started-user-state 0" -> shellOutput("RUNNING_UNLOCKED\n")
                    "dumpsys account --checkin" -> shellOutput("User UserInfo{0:Owner:c13}:\n")
                    "dumpsys lock_settings" ->
                        shellOutput("User State:\n  User 0\n    CredentialType: PIN\n")
                    "dumpsys package com.example.outer" ->
                        shellOutput(
                            packageDump(
                                "com.example.outer",
                                stopped = false,
                                runtimePermissions =
                                    listOf(
                                        "android.permission.POST_NOTIFICATIONS: granted=true, flags=[ USER_SET ]"
                                    ),
                            )
                        )
                    "pm clear com.example.outer" -> shellOutput("Success\n")
                    else -> null
                }
            }
            val freshExt =
                BackupRestoreExtension({ freshDevice.session }, deviceLockManager = lockManager)
            val freshRoot = contextWithRootStore(FakeStore().also { stores += it })
            val freshClass = childContext(freshRoot, "$CLASS_ID-fresh")
            val freshTest =
                createChildContext(
                    parent = freshClass,
                    uniqueId = "$CLASS_ID-fresh/[method:dummyMethod()]",
                    stores = stores,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            freshExt.beforeAll(freshClass)
            freshExt.beforeEach(freshTest)
            freshExt.resolveParameter(parameterContext(method, 0), freshTest)
            assertTrue(lockManager.isLocked(SERIAL_2))
            freshExt.afterEach(freshTest)
            assertFalse(lockManager.isLocked(SERIAL_2))
            freshExt.afterAll(freshClass)
            extension.afterAll(testClass)

            val cmds = freshDevice.commands
            val bootIdx = cmds.indexOf("getprop sys.boot_completed")
            val userIdx = cmds.indexOf("am get-current-user")
            val stateIdx = cmds.indexOf("am get-started-user-state 0")
            val acctIdx = cmds.indexOf("dumpsys account --checkin")
            val permReadIdx = cmds.indexOf("dumpsys package com.example.outer")
            val taskIdx = cmds.indexOf("am stack list")
            val stopIdx = cmds.indexOf("am force-stop com.example.outer")
            val clearIdx = cmds.indexOf("pm clear com.example.outer")
            val grantIdx =
                cmds.indexOf("pm grant com.example.outer android.permission.POST_NOTIFICATIONS")
            assertTrue(
                bootIdx in 0 until userIdx &&
                    userIdx < stateIdx &&
                    stateIdx < acctIdx &&
                    acctIdx < permReadIdx &&
                    permReadIdx < taskIdx &&
                    taskIdx < stopIdx &&
                    stopIdx < clearIdx &&
                    clearIdx < grantIdx,
                "Unexpected setup command order: $cmds",
            )
        }

    @Test
    fun resolveParameterFailsOnUnboundDisconnectedAnnotationSerialInsteadOfFallingThrough() =
        withDeviceProperties("${SERIAL_PROPERTY}s" to FAKE_SERIAL) {
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            val published = LinkedHashMap<String, String>()
            val extension = BackupRestoreExtension({ device.session }, adbTimeoutMs = 50L)
            val testClass = childContext(context, CLASS_ID)
            val test =
                createChildContext(
                    parent = testClass,
                    uniqueId = TEST_ID,
                    stores = stores,
                    reportSink = published,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            val method = controllerMethod("explicitSerialMethod", 1)
            extension.beforeAll(testClass)
            extension.beforeEach(test)

            val err =
                assertFailsWith<IllegalStateException> {
                    extension.resolveParameter(parameterContext(method, 0), test)
                }

            assertEquals(
                BackupErrorCode.NO_MATCHING_DEVICE.name,
                published[BackupReportKeys.ERROR_CODE],
            )
            assertContains(err.message.orEmpty(), "Serial='emulator-5560'")
            assertContains(
                err.message.orEmpty(),
                "androidx.test.backup.device.serial.emulator-5560",
            )
            extension.afterEach(test)
            extension.afterAll(testClass)
        }

    @Test
    fun resolveParameterReportsNonOnlineDevicesWhenNoOnlineDeviceIsDetected() =
        withDeviceProperties {
            stubConnectedDevicesWithStates(
                device.session,
                "emulator-5554" to DeviceState.UNAUTHORIZED,
                "emulator-5556" to DeviceState.OFFLINE,
            )
            val published = LinkedHashMap<String, String>()
            val extension = BackupRestoreExtension({ device.session }, adbTimeoutMs = 50L)
            val testClass = childContext(context, CLASS_ID)
            val test =
                createChildContext(
                    parent = testClass,
                    uniqueId = TEST_ID,
                    stores = stores,
                    reportSink = published,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            val method = controllerMethod("singleSourceRoleMethod", 1)
            extension.beforeAll(testClass)
            extension.beforeEach(test)

            val err =
                assertFailsWith<IllegalStateException> {
                    extension.resolveParameter(parameterContext(method, 0), test)
                }

            assertEquals(
                BackupErrorCode.NO_ONLINE_DEVICE.name,
                published[BackupReportKeys.ERROR_CODE],
            )
            assertContains(err.message.orEmpty(), "emulator-5554 (unauthorized)")
            assertContains(err.message.orEmpty(), "emulator-5556 (offline)")
            extension.afterEach(test)
            extension.afterAll(testClass)
        }

    @Test
    fun resolveParameterLogsDeviceSourcePreflightSummaryAndWarningsOncePerDevice() =
        withSuiteSink { sink ->
            System.setProperty("$SERIAL_PROPERTY.source", FAKE_SERIAL)
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.stubReadonlyProperties(mapOf("ro.product.model" to "Pixel 8"))
            device.onShell { cmd ->
                when (cmd) {
                    "am get-current-user" -> shellOutput("0\n")
                    "am get-started-user-state 0" -> shellOutput("RUNNING_UNLOCKED\n")
                    "pm list packages --show-versioncode com.google.android.gms" ->
                        shellOutput("package:com.google.android.gms versionCode:263933038\n")
                    "pm path com.android.vending" -> shellOutput("package:/system/vending.apk\n")
                    "dumpsys account --checkin" -> shellOutput("User UserInfo{0:Owner:c13}:\n")
                    "dumpsys lock_settings" ->
                        shellOutput("User State:\n  User 0\n    CredentialType: NONE\n")
                    "pm clear com.example.outer" -> shellOutput("Success\n")
                    else -> null
                }
            }
            val infoLogs = mutableListOf<String>()
            val warnLogs = mutableListOf<String>()
            val extLogger = Logger.getLogger(BackupRestoreExtension::class.java.name)
            val handler =
                object : Handler() {
                    override fun publish(record: LogRecord) {
                        when (record.level) {
                            Level.INFO -> infoLogs += record.message.orEmpty()
                            Level.WARNING -> warnLogs += record.message.orEmpty()
                        }
                    }

                    override fun flush() {}

                    override fun close() {}
                }
            extLogger.addHandler(handler)
            try {
                val extension = BackupRestoreExtension({ device.session }, sink)
                val testClass = childContext(context, CLASS_ID, suiteSink = sink)
                val test1 =
                    childContext(
                        testClass,
                        "$CLASS_ID/[method:testOne()]",
                        suiteSink = sink,
                        testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                    )
                val test2 =
                    childContext(
                        testClass,
                        "$CLASS_ID/[method:testTwo()]",
                        suiteSink = sink,
                        testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                    )
                val method = controllerMethod("singleSourceRoleMethod", 1)

                extension.beforeAll(testClass)
                extension.beforeEach(test1)
                extension.resolveParameter(parameterContext(method, 0), test1)
                extension.afterEach(test1)

                extension.beforeEach(test2)
                extension.resolveParameter(parameterContext(method, 0), test2)
                extension.afterEach(test2)
                extension.afterAll(testClass)

                assertTrue(
                    infoLogs.any {
                        "source -> $FAKE_SERIAL ($SERIAL_PROPERTY.source)" in it
                    },
                    "Expected resolution log, got: $infoLogs",
                )
                assertEquals(
                    1,
                    infoLogs.count {
                        it ==
                            "Device preflight [$FAKE_SERIAL]: api=34, playServices=26.39.33, " +
                                "googleAccount=false, screenLock=false, e2eeAvailable=false, " +
                                "currentUser=0, userUnlocked=true"
                    },
                    "Expected preflight log once per serial, got: $infoLogs",
                )
                assertTrue(
                    warnLogs.any { "no Google account and no secure screen lock" in it },
                    "Expected upfront E2EE warning, got: $warnLogs",
                )

                val record = sink.recordOf(test1)
                val actor = record.actors.single()
                assertEquals(false, actor.googleAccount)
                assertEquals(false, actor.screenLock)
                assertEquals(false, actor.e2eeAvailable)
                assertEquals(0, actor.currentUser)
                assertEquals(true, actor.userUnlocked)
                val attrs = record.summaryAttributes.associateBy { it.key }
                assertEquals(
                    "user=0, unlocked=true, account=false, lock=false, e2ee=false",
                    attrs["preflight"]?.value,
                )
            } finally {
                extLogger.removeHandler(handler)
            }
        }

    /** The coverage agent has to be gone before the ADB session closes. */
    @Test
    fun codeCoverageIsCollectedUntilTheEndOfTheTestRun() = withSuiteSink { sink ->
        val app = FakeCoveredApp("com.example.outer", tempFolder.newFolder("device"))
        val device = FakeAdbDevice(SERIAL_1)
        device.stubOnlineDevices(SERIAL_1 to 34)
        device.onShell { command ->
            if (command == "pm clear com.example.outer") shellOutput("Success\n")
            else app.answer(command)
        }
        val suiteFile =
            suitePropertiesFile(
                TESTED_APPLICATION_ID to "com.example.outer",
                "com.android.agp.test.COVERAGE_TYPE" to "ON_THE_FLY",
                "com.android.junit.engine.coverage.dir" to tempFolder.newFolder("coverage").path,
                "android-test.test-package-id" to "com.example.outer.test",
                "com.android.tools.coverage.dumpOnKill" to "true",
            )
        val extension =
            BackupRestoreExtension(
                adbSessionProvider = { device.session },
                fileAttachmentPublisher = sink,
                suitePropertiesPathProvider = { suiteFile.path },
            )
        val testClass =
            childContext(
                context,
                CLASS_ID,
                suiteSink = sink,
                testClass = AutomaticallyIsolatedConfiguredClass::class.java,
            )
        val test =
            childContext(
                testClass,
                TEST_ID,
                suiteSink = sink,
                testClass = AutomaticallyIsolatedConfiguredClass::class.java,
            )
        extension.beforeAll(testClass)
        extension.beforeEach(test)

        val controller =
            extension.resolveParameter(
                parameterContext(controllerMethod("singleSourceRoleMethod", 1), 0),
                test,
            ) as BackupRestoreControllerImpl
        runBlocking { controller.coverage!!.beforeStart() }
        assertNotNull(app.registeredAgent)

        extension.afterEach(test)
        extension.afterAll(testClass)
        var agentWhenAdbCloses: String? = "not closed"
        doAnswer { agentWhenAdbCloses = app.registeredAgent }.`when`(device.session).close()
        rootStore.closeAll()

        assertNull(agentWhenAdbCloses)
    }

    @Test
    fun resolveParameterUsesAgpSuitePropertySerialIdsEndToEndAndLogsSource() =
        withSuiteSink { sink ->
            val targetDevice = FakeAdbDevice(SERIAL_2)
            targetDevice.stubOnlineDevices(SERIAL_2 to 34)
            targetDevice.onShell { cmd ->
                if (cmd == "pm clear com.example.outer") shellOutput("Success\n") else null
            }
            val suiteFile = suitePropertiesFile(AGP_SERIAL_IDS to SERIAL_2)
            val infoLogs = mutableListOf<String>()
            val extLogger = Logger.getLogger(BackupRestoreExtension::class.java.name)
            val handler =
                object : Handler() {
                    override fun publish(record: LogRecord) {
                        if (record.level == Level.INFO) infoLogs += record.message.orEmpty()
                    }

                    override fun flush() {}

                    override fun close() {}
                }
            extLogger.addHandler(handler)
            try {
                val extension =
                    BackupRestoreExtension({ targetDevice.session }, sink, { suiteFile.path })
                val testClass = childContext(context, CLASS_ID, suiteSink = sink)
                val test =
                    childContext(
                        testClass,
                        TEST_ID,
                        suiteSink = sink,
                        testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                    )
                val method =
                    BackupRestoreExtensionTest::class
                        .java
                        .getDeclaredMethod(
                            "dummyMethod",
                            BackupRestoreController::class.java,
                            String::class.java,
                        )
                extension.beforeAll(testClass)
                extension.beforeEach(test)
                val resolved =
                    extension.resolveParameter(parameterContext(method, 0), test)
                        as BackupRestoreControllerImpl
                extension.afterEach(test)
                extension.afterAll(testClass)

                assertEquals(SERIAL_2, resolved.serialNumber)
                assertTrue(
                    infoLogs.any { "parameter 0 -> $SERIAL_2 ($AGP_SERIAL_IDS)" in it },
                    "Expected AGP serial source log, got: $infoLogs",
                )

                // AGP suite serial list naming an offline serial fails instead of falling back to
                // an unselected online device.
                val missingFile =
                    tempFolder.newFile("missing-serial-inputs.properties").apply {
                        writeText("$AGP_SERIAL_IDS=emulator-5599\n")
                    }
                val missingExtension =
                    BackupRestoreExtension(
                        adbSessionProvider = { targetDevice.session },
                        fileAttachmentPublisher = sink,
                        adbTimeoutMs = 50L,
                        suitePropertiesPathProvider = { missingFile.path },
                    )
                val missingCtx =
                    childContext(
                        testClass,
                        "$CLASS_ID/[method:testTwo()]",
                        suiteSink = sink,
                        testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                    )
                missingExtension.beforeEach(missingCtx)
                val err =
                    assertFailsWith<IllegalStateException> {
                        missingExtension.resolveParameter(parameterContext(method, 0), missingCtx)
                    }
                assertContains(err.message.orEmpty(), "AllowedSerials=[emulator-5599]")
                missingExtension.afterEach(missingCtx)
            } finally {
                extLogger.removeHandler(handler)
            }
        }

    @Test
    fun perSerialLockSerializesConcurrentTestsOnSameSerialAndReleasesInAfterEach() =
        withDeviceProperties {
            val lockManager = DeviceSerialLockManager()
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                if (cmd == "pm clear com.example.outer") shellOutput("Success\n") else null
            }
            val method =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            val active = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)
            val firstEntered = CountDownLatch(1)
            val secondStarting = CountDownLatch(1)
            val secondEntered = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(2)
            try {
                fun runTest(testId: String, waitOnFirst: Boolean) {
                    val localRootStore = FakeStore()
                    val localStores = mutableListOf(localRootStore)
                    val localRoot = contextWithRootStore(localRootStore)
                    val extension =
                        BackupRestoreExtension({ device.session }, deviceLockManager = lockManager)
                    val classCtx = createChildContext(localRoot, "$CLASS_ID-$testId", localStores)
                    val testCtx =
                        createChildContext(
                            parent = classCtx,
                            uniqueId = "$CLASS_ID-$testId/[method:testOne()]",
                            stores = localStores,
                            testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                        )
                    try {
                        extension.beforeAll(classCtx)
                        extension.beforeEach(testCtx)
                        if (waitOnFirst) {
                            assertTrue(firstEntered.await(5, TimeUnit.SECONDS))
                            secondStarting.countDown()
                        }
                        extension.resolveParameter(parameterContext(method, 0), testCtx)
                        if (waitOnFirst) {
                            secondEntered.countDown()
                        }
                        val now = active.incrementAndGet()
                        maxConcurrent.accumulateAndGet(now, Math::max)
                        assertTrue(lockManager.isLocked(FAKE_SERIAL))
                        if (!waitOnFirst) {
                            firstEntered.countDown()
                            assertTrue(secondStarting.await(5, TimeUnit.SECONDS))
                            assertFalse(
                                secondEntered.await(150, TimeUnit.MILLISECONDS),
                                "Second test must wait until the first releases the device lock",
                            )
                        }
                        active.decrementAndGet()
                    } finally {
                        extension.afterEach(testCtx)
                        extension.afterAll(classCtx)
                        localStores.asReversed().forEach { it.closeAll() }
                    }
                }

                val f1 = pool.submit(Callable { runTest("t1", waitOnFirst = false) })
                val f2 = pool.submit(Callable { runTest("t2", waitOnFirst = true) })
                f1.get(10, TimeUnit.SECONDS)
                f2.get(10, TimeUnit.SECONDS)
            } finally {
                pool.shutdownNow()
            }

            assertEquals(1, maxConcurrent.get())
            assertFalse(lockManager.isLocked(FAKE_SERIAL))
        }

    @Test
    fun concurrentPerMethodConstructorInjectionOnSharedClassContextKeepsCapturesAndLocksIsolated() =
        withSuiteSink { sink ->
            val lockManager = DeviceSerialLockManager()
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                if (cmd == "pm clear $PACKAGE") shellOutput("Success\n") else null
            }
            val extension =
                BackupRestoreExtension({ device.session }, sink, deviceLockManager = lockManager)
            val classCtx =
                createChildContext(
                    parent = context,
                    uniqueId = CLASS_ID,
                    stores = stores,
                    suiteSink = sink,
                    testClass = ConstructorInjectedTestClass::class.java,
                )
            val ctor = ConstructorInjectedTestClass::class.java.declaredConstructors.single()
            val paramCtx = mock(ParameterContext::class.java)
            `when`(paramCtx.parameter).thenReturn(ctor.parameters[0])
            `when`(paramCtx.index).thenReturn(0)

            extension.beforeAll(classCtx)

            val firstResolved = CountDownLatch(1)
            val secondStarting = CountDownLatch(1)
            val secondResolved = CountDownLatch(1)
            val active = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)
            val pool = Executors.newFixedThreadPool(2)
            try {
                fun runCtorTest(methodName: String, waitOnFirst: Boolean) {
                    val localStores = mutableListOf<FakeStore>()
                    val methodCtx =
                        createChildContext(
                            parent = classCtx,
                            uniqueId = "$CLASS_ID/[method:$methodName()]",
                            stores = localStores,
                            suiteSink = sink,
                            testClass = ConstructorInjectedTestClass::class.java,
                        )
                    try {
                        if (waitOnFirst) {
                            assertTrue(firstResolved.await(5, TimeUnit.SECONDS))
                            secondStarting.countDown()
                        }
                        extension.resolveParameter(paramCtx, classCtx)
                        if (waitOnFirst) {
                            secondResolved.countDown()
                        }
                        val now = active.incrementAndGet()
                        maxConcurrent.accumulateAndGet(now, Math::max)
                        assertTrue(lockManager.isLocked(FAKE_SERIAL))
                        if (!waitOnFirst) {
                            firstResolved.countDown()
                            assertTrue(secondStarting.await(5, TimeUnit.SECONDS))
                            assertFalse(
                                secondResolved.await(150, TimeUnit.MILLISECONDS),
                                "Second thread must not evict first thread's capture or lock",
                            )
                        }
                        extension.beforeEach(methodCtx)
                        val capture = assertNotNull(extension.captureOrNull(methodCtx))
                        assertEquals(methodName, capture.testMethodName)
                        active.decrementAndGet()
                    } finally {
                        extension.afterEach(methodCtx)
                        localStores.asReversed().forEach { it.closeAll() }
                    }
                }

                val f1 = pool.submit(Callable { runCtorTest("testOne", waitOnFirst = false) })
                val f2 = pool.submit(Callable { runCtorTest("testTwo", waitOnFirst = true) })
                f1.get(10, TimeUnit.SECONDS)
                f2.get(10, TimeUnit.SECONDS)

                // An orphaned pending capture left by another thread still closes on afterAll.
                pool
                    .submit(Callable { extension.resolveParameter(paramCtx, classCtx) })
                    .get(10, TimeUnit.SECONDS)
                assertTrue(lockManager.isLocked(FAKE_SERIAL))
            } finally {
                pool.shutdownNow()
            }

            extension.afterAll(classCtx)

            assertEquals(1, maxConcurrent.get())
            assertFalse(lockManager.isLocked(FAKE_SERIAL))
            assertEquals(0, HostLogManager.activeCollectorCountForTesting())
        }

    @Test
    fun perSerialLockAllowsParallelDifferentSerialsPreventsDeadlockAndSupportsCrossThreadRelease() {
        val lockManager = DeviceSerialLockManager()
        val pool = Executors.newFixedThreadPool(2)
        try {
            // 1. Different serials proceed concurrently without blocking each other.
            val barrier = CyclicBarrier(2)
            val parallel1 =
                pool.submit(
                    Callable {
                        lockManager.acquireAll(listOf(SERIAL_1), owner = Any()).use {
                            barrier.await(5, TimeUnit.SECONDS)
                        }
                    }
                )
            val parallel2 =
                pool.submit(
                    Callable {
                        lockManager.acquireAll(listOf(SERIAL_2), owner = Any()).use {
                            barrier.await(5, TimeUnit.SECONDS)
                        }
                    }
                )
            parallel1.get(10, TimeUnit.SECONDS)
            parallel2.get(10, TimeUnit.SECONDS)

            // 2. Opposite multi-serial orderings never AB-BA deadlock.
            val startGate = CyclicBarrier(2)
            val d1 =
                pool.submit(
                    Callable {
                        startGate.await(5, TimeUnit.SECONDS)
                        repeat(25) {
                            lockManager.acquireAll(listOf(SERIAL_1, SERIAL_2), owner = Any()).use {
                                Thread.yield()
                            }
                        }
                    }
                )
            val d2 =
                pool.submit(
                    Callable {
                        startGate.await(5, TimeUnit.SECONDS)
                        repeat(25) {
                            lockManager.acquireAll(listOf(SERIAL_2, SERIAL_1), owner = Any()).use {
                                Thread.yield()
                            }
                        }
                    }
                )
            d1.get(10, TimeUnit.SECONDS)
            d2.get(10, TimeUnit.SECONDS)

            // 3. Lease acquired on thread A can be released cleanly on thread B, and sibling
            // captures under a shared parent capture still serialize.
            val parentOwner = Any()
            val parentLease = lockManager.acquireAll(listOf(SERIAL_1), owner = parentOwner)
            val child1Lease =
                pool
                    .submit(
                        Callable {
                            lockManager.acquireAll(
                                listOf(SERIAL_1),
                                owner = Any(),
                                ancestorOwners = setOf(parentOwner),
                            )
                        }
                    )
                    .get(5, TimeUnit.SECONDS)
            val child2Acquired = CountDownLatch(1)
            val child2Future =
                pool.submit(
                    Callable {
                        lockManager
                            .acquireAll(
                                listOf(SERIAL_1),
                                owner = Any(),
                                ancestorOwners = setOf(parentOwner),
                            )
                            .use { child2Acquired.countDown() }
                    }
                )
            // Sibling child 2 must wait while child 1 holds the device under the shared parent.
            assertFalse(child2Acquired.await(75, TimeUnit.MILLISECONDS))
            child1Lease.close() // Released from main thread (different from acquiring thread).
            child2Future.get(5, TimeUnit.SECONDS)
            assertTrue(child2Acquired.await(0, TimeUnit.MILLISECONDS))
            parentLease.close()
            assertFalse(lockManager.isLocked(SERIAL_1))
            assertFalse(lockManager.isLocked(SERIAL_2))
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun perMethodConstructorFailureReleasesPendingLeasesImmediatelyAndSkipsInheritedLocks() =
        withSuiteSink { sink ->
            val lockManager = DeviceSerialLockManager()

            // 1. Two-param PER_METHOD constructor: param 0 acquires SERIAL_1, param 1 fails
            // (SERIAL_2 missing). SERIAL_1 must be released immediately without waiting for
            // afterAll or same-thread eviction.
            val dev1 = FakeAdbDevice(SERIAL_1)
            dev1.stubOnlineDevices(SERIAL_1 to 34)
            dev1.onShell { cmd ->
                when {
                    cmd == "pm clear $PACKAGE" -> shellOutput("Success\n")
                    cmd == "date +%s" -> shellOutput("1700000000\n")
                    cmd.startsWith("logcat ") -> shellOutput("E Init: param 1 failed\n")
                    else -> null
                }
            }
            val twoParamExt =
                BackupRestoreExtension(
                    adbSessionProvider = { dev1.session },
                    fileAttachmentPublisher = sink,
                    adbTimeoutMs = 50L,
                    deviceLockManager = lockManager,
                )
            val twoParamRoot = contextWithRootStore(FakeStore().also { stores += it })
            val twoParamClassCtx =
                createChildContext(
                    parent = twoParamRoot,
                    uniqueId = "$CLASS_ID-twoparam",
                    stores = stores,
                    suiteSink = sink,
                    testClass = TwoParamPerMethodCtorTestClass::class.java,
                )
            val twoParamCtor =
                TwoParamPerMethodCtorTestClass::class.java.declaredConstructors.single()
            val param0Ctx =
                mock(ParameterContext::class.java).also {
                    `when`(it.parameter).thenReturn(twoParamCtor.parameters[0])
                    `when`(it.index).thenReturn(0)
                }
            val param1Ctx =
                mock(ParameterContext::class.java).also {
                    `when`(it.parameter).thenReturn(twoParamCtor.parameters[1])
                    `when`(it.index).thenReturn(1)
                }

            twoParamExt.beforeAll(twoParamClassCtx)
            twoParamExt.resolveParameter(param0Ctx, twoParamClassCtx)
            assertTrue(lockManager.isLocked(SERIAL_1))

            val param1Err =
                assertFailsWith<IllegalStateException> {
                    twoParamExt.resolveParameter(param1Ctx, twoParamClassCtx)
                }
            assertFalse(lockManager.isLocked(SERIAL_1))
            val dev1CmdsBeforeAfterAll = dev1.commands.size
            assertTrue(
                dev1.commands.any { it.startsWith("logcat ") },
                "Expected logcat to be pre-captured while SERIAL_1 lock was still held",
            )
            val pool = Executors.newSingleThreadExecutor()
            try {
                pool
                    .submit(
                        Callable {
                            lockManager
                                .acquireAll(
                                    serials = listOf(SERIAL_1),
                                    owner = "other-thread-test",
                                    timeoutMs = 150L,
                                )
                                .close()
                        }
                    )
                    .get(5, TimeUnit.SECONDS)
            } finally {
                pool.shutdownNow()
            }
            twoParamExt.afterAll(twoParamClassCtx)
            assertFalse(lockManager.isLocked(SERIAL_1))
            assertEquals(
                dev1CmdsBeforeAfterAll,
                dev1.commands.size,
                "afterAll must not perform device I/O after SERIAL_1 was unlocked",
            )
            assertTrue(
                param1Err.suppressed.any { it.toString().startsWith("Device logs saved to ") }
            )

            // 2. Single-param PER_METHOD constructor where prepare fails after participant
            // registration releases the lock immediately while still saving eviction logcat.
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                when {
                    cmd == "pm clear $PACKAGE" -> shellOutput("Failed\n", exitCode = 1)
                    cmd == "date +%s" -> shellOutput("1700000000\n")
                    cmd.startsWith("logcat ") -> shellOutput("E PmClear: failed in ctor\n")
                    else -> null
                }
            }
            val prepFailExt =
                BackupRestoreExtension({ device.session }, sink, deviceLockManager = lockManager)
            val prepClassCtx =
                createChildContext(
                    parent = context,
                    uniqueId = "$CLASS_ID-prepfail",
                    stores = stores,
                    suiteSink = sink,
                    testClass = ConstructorInjectedTestClass::class.java,
                )
            val singleCtor = ConstructorInjectedTestClass::class.java.declaredConstructors.single()
            val singleParamCtx =
                mock(ParameterContext::class.java).also {
                    `when`(it.parameter).thenReturn(singleCtor.parameters[0])
                    `when`(it.index).thenReturn(0)
                }
            prepFailExt.beforeAll(prepClassCtx)
            val prepErr =
                assertFailsWith<IOException> {
                    prepFailExt.resolveParameter(singleParamCtx, prepClassCtx)
                }
            assertFalse(lockManager.isLocked(FAKE_SERIAL))
            val prepCmdsBeforeAfterAll = device.commands.size
            lockManager
                .acquireAll(listOf(FAKE_SERIAL), owner = "concurrent-test", timeoutMs = 150L)
                .close()

            prepFailExt.afterAll(prepClassCtx)
            assertEquals(
                prepCmdsBeforeAfterAll,
                device.commands.size,
                "afterAll must not perform device I/O after FAKE_SERIAL was unlocked",
            )
            assertTrue(prepErr.suppressed.any { it.toString().startsWith("Device logs saved to ") })
            assertTrue(prepErr.suppressed.any { "Failed at Prepare" in it.toString() })

            // 3. beforeEach does not acquire inherited locks when executionException is already
            // set.
            device.onShell { cmd ->
                if (cmd == "pm clear $PACKAGE") shellOutput("Success\n") else null
            }
            val inheritedExt =
                BackupRestoreExtension({ device.session }, sink, deviceLockManager = lockManager)
            val parentClassCtx =
                createChildContext(
                    parent = context,
                    uniqueId = "$CLASS_ID-inherited",
                    stores = stores,
                    suiteSink = sink,
                    testClass = ConfiguredTestClass::class.java,
                )
            val beforeAllMethod =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            inheritedExt.beforeAll(parentClassCtx)
            inheritedExt.resolveParameter(parameterContext(beforeAllMethod, 0), parentClassCtx)
            val parentCapture = assertNotNull(inheritedExt.captureOrNull(parentClassCtx))
            assertEquals(listOf(FAKE_SERIAL), lockManager.serialsHeldBy(parentCapture))

            val failedMethodCtx =
                createChildContext(
                    parent = parentClassCtx,
                    uniqueId = "$CLASS_ID-inherited/[method:testOne()]",
                    stores = stores,
                    failureProvider = { IllegalStateException("constructor failed") },
                    suiteSink = sink,
                    testClass = ConfiguredTestClass::class.java,
                )
            inheritedExt.beforeEach(failedMethodCtx)
            val failedCapture = assertNotNull(inheritedExt.captureOrNull(failedMethodCtx))
            assertEquals(emptyList(), lockManager.serialsHeldBy(failedCapture))

            inheritedExt.afterEach(failedMethodCtx)
            inheritedExt.afterAll(parentClassCtx)
            assertFalse(lockManager.isLocked(FAKE_SERIAL))
        }

    @Test
    fun resolveParameterWaitsForMatchingDeviceWhenUnrelatedDeviceIsAlreadyOnline() =
        withSuiteSink { sink ->
            val targetDevice = FakeAdbDevice(SERIAL_2, allowStubbedOnlineDevices = true)
            targetDevice.stubOnlineDevices(SERIAL_1 to 34, SERIAL_2 to 34)
            targetDevice.onShell { cmd ->
                if (cmd == "pm clear com.example.outer") shellOutput("Success\n") else null
            }

            fun connectedDevice(serial: String, state: DeviceState): ConnectedDevice =
                mock(ConnectedDevice::class.java).also { cd ->
                    `when`(cd.session).thenReturn(targetDevice.session)
                    `when`(cd.deviceInfoFlow)
                        .thenReturn(
                            MutableStateFlow(DeviceInfo(serialNumber = serial, deviceState = state))
                        )
                }

            val devicesFlow =
                MutableStateFlow(
                    ConnectedDeviceList(
                        listOf(
                            connectedDevice(SERIAL_1, DeviceState.ONLINE),
                            connectedDevice(SERIAL_2, DeviceState.OFFLINE),
                        ),
                        StateFlowStatus.active,
                    )
                )
            val tracker = mock(ConnectedDevicesTracker::class.java)
            `when`(tracker.session).thenReturn(targetDevice.session)
            `when`(tracker.connectedDevices).thenReturn(devicesFlow)
            `when`(targetDevice.session.connectedDevicesTracker).thenReturn(tracker)

            val suiteFile = suitePropertiesFile(AGP_SERIAL_IDS to SERIAL_2)
            val extension =
                BackupRestoreExtension(
                    adbSessionProvider = { targetDevice.session },
                    fileAttachmentPublisher = sink,
                    adbTimeoutMs = 3_000L,
                    suitePropertiesPathProvider = { suiteFile.path },
                )
            val testClass = childContext(context, CLASS_ID, suiteSink = sink)
            val test =
                childContext(
                    testClass,
                    TEST_ID,
                    suiteSink = sink,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            val method =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            val scheduler = Executors.newSingleThreadScheduledExecutor()
            try {
                extension.beforeAll(testClass)
                extension.beforeEach(test)
                scheduler.schedule(
                    {
                        devicesFlow.value =
                            ConnectedDeviceList(
                                listOf(
                                    connectedDevice(SERIAL_1, DeviceState.ONLINE),
                                    connectedDevice(SERIAL_2, DeviceState.ONLINE),
                                ),
                                StateFlowStatus.active,
                            )
                    },
                    100L,
                    TimeUnit.MILLISECONDS,
                )
                val resolved =
                    extension.resolveParameter(parameterContext(method, 0), test)
                        as BackupRestoreControllerImpl
                assertEquals(SERIAL_2, resolved.serialNumber)
                extension.afterEach(test)
                extension.afterAll(testClass)
            } finally {
                scheduler.shutdownNow()
            }
        }

    @Test
    fun concurrentTestsWithAgpPoolAcquireUnlockedDevicesInParallelAndPinMultiParamAssignments() =
        withDeviceProperties {
            val lockManager = DeviceSerialLockManager()
            val multiDevice = FakeAdbDevice(SERIAL_1, allowStubbedOnlineDevices = true)
            multiDevice.stubOnlineDevices(SERIAL_1 to 34, SERIAL_2 to 34, "emulator-5558" to 34)
            multiDevice.onShell { cmd ->
                if (cmd == "pm clear com.example.outer") shellOutput("Success\n") else null
            }
            val suiteFile = suitePropertiesFile(AGP_SERIAL_IDS to "$SERIAL_1,$SERIAL_2")
            val singleMethod =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "dummyMethod",
                        BackupRestoreController::class.java,
                        String::class.java,
                    )
            val bothHoldingLocks = CyclicBarrier(2)
            val pool = Executors.newFixedThreadPool(2)
            try {
                fun runSingle(id: String): String {
                    val localRootStore = FakeStore()
                    val localStores = mutableListOf(localRootStore)
                    val localRoot = contextWithRootStore(localRootStore)
                    val ext =
                        BackupRestoreExtension(
                            adbSessionProvider = { multiDevice.session },
                            deviceLockManager = lockManager,
                            suitePropertiesPathProvider = { suiteFile.path },
                        )
                    val classCtx = createChildContext(localRoot, "$CLASS_ID-$id", localStores)
                    val testCtx =
                        createChildContext(
                            parent = classCtx,
                            uniqueId = "$CLASS_ID-$id/[method:testOne()]",
                            stores = localStores,
                            testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                        )
                    return try {
                        ext.beforeAll(classCtx)
                        ext.beforeEach(testCtx)
                        val ctrl =
                            ext.resolveParameter(parameterContext(singleMethod, 0), testCtx)
                                as BackupRestoreControllerImpl
                        // Both workers must reach the barrier concurrently on different devices.
                        bothHoldingLocks.await(5, TimeUnit.SECONDS)
                        ctrl.serialNumber
                    } finally {
                        ext.afterEach(testCtx)
                        ext.afterAll(classCtx)
                        localStores.asReversed().forEach { it.closeAll() }
                    }
                }

                val f1 = pool.submit(Callable { runSingle("p1") })
                val f2 = pool.submit(Callable { runSingle("p2") })
                assertEquals(
                    setOf(SERIAL_1, SERIAL_2),
                    setOf(f1.get(10, TimeUnit.SECONDS), f2.get(10, TimeUnit.SECONDS)),
                )
            } finally {
                pool.shutdownNow()
            }
            assertFalse(lockManager.isLocked(SERIAL_1))
            assertFalse(lockManager.isLocked(SERIAL_2))

            // Multi-parameter assignment pins chosen unlocked devices across parameter calls even
            // if an earlier-ordered serial unlocks between param 0 and param 1.
            val busyLease = lockManager.acquireAll(listOf(SERIAL_1), owner = "other-test")
            val multiExt =
                BackupRestoreExtension(
                    adbSessionProvider = { multiDevice.session },
                    deviceLockManager = lockManager,
                )
            val multiClassCtx = childContext(context, "$CLASS_ID-multi")
            val multiTestCtx =
                createChildContext(
                    parent = multiClassCtx,
                    uniqueId = "$CLASS_ID-multi/[method:testTwo()]",
                    stores = stores,
                    testClass = AutomaticallyIsolatedConfiguredClass::class.java,
                )
            val migrationMethod =
                BackupRestoreExtensionTest::class
                    .java
                    .getDeclaredMethod(
                        "migrationMethod",
                        BackupRestoreController::class.java,
                        Path::class.java,
                        BackupRestoreController::class.java,
                    )
            try {
                multiExt.beforeAll(multiClassCtx)
                multiExt.beforeEach(multiTestCtx)
                val source =
                    multiExt.resolveParameter(parameterContext(migrationMethod, 0), multiTestCtx)
                        as BackupRestoreControllerImpl
                assertEquals(SERIAL_2, source.serialNumber)
                // Unlock SERIAL_1 before param 1 resolves; param 1 must still get emulator-5558.
                busyLease.close()
                val target =
                    multiExt.resolveParameter(parameterContext(migrationMethod, 2), multiTestCtx)
                        as BackupRestoreControllerImpl
                assertEquals("emulator-5558", target.serialNumber)
            } finally {
                busyLease.close()
                multiExt.afterEach(multiTestCtx)
                multiExt.afterAll(multiClassCtx)
            }
            assertFalse(lockManager.isLocked(SERIAL_2))
            assertFalse(lockManager.isLocked("emulator-5558"))
        }

    @Test
    fun deviceSerialLockManagerDetectsDeadlockCyclesAndFailsFast() {
        val lockManager = DeviceSerialLockManager()
        val ownerA =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.TestA",
                testMethodName = "testAlpha",
            )
        val ownerB =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.TestB",
                testMethodName = "testBeta",
            )
        val classA =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = true,
                testClassName = "com.example.ClassA",
                testMethodName = null,
            )
        val classB =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = true,
                testClassName = "com.example.ClassB",
                testMethodName = null,
            )
        val methodA =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.ClassA",
                testMethodName = "testOne",
                parent = classA,
            )
        val methodB =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.ClassB",
                testMethodName = "testTwo",
                parent = classB,
            )
        val pool = Executors.newFixedThreadPool(2)
        try {
            // 1. Direct AB-BA across two incremental acquireAll calls fails fast instead of waiting
            // for the timeout.
            val bothAcquiredFirst = CyclicBarrier(2)
            val futureA =
                pool.submit(
                    Callable {
                        lockManager.acquireAll(listOf(SERIAL_1), owner = ownerA).use {
                            bothAcquiredFirst.await(5, TimeUnit.SECONDS)
                            try {
                                lockManager
                                    .acquireAll(
                                        serials = listOf(SERIAL_2),
                                        owner = ownerA,
                                        timeoutMs = 60_000L,
                                    )
                                    .use {}
                                null
                            } catch (e: IllegalStateException) {
                                e
                            }
                        }
                    }
                )
            val futureB =
                pool.submit(
                    Callable {
                        lockManager.acquireAll(listOf(SERIAL_2), owner = ownerB).use {
                            bothAcquiredFirst.await(5, TimeUnit.SECONDS)
                            try {
                                lockManager
                                    .acquireAll(
                                        serials = listOf(SERIAL_1),
                                        owner = ownerB,
                                        timeoutMs = 60_000L,
                                    )
                                    .use {}
                                null
                            } catch (e: IllegalStateException) {
                                e
                            }
                        }
                    }
                )

            val errors =
                listOfNotNull(futureA.get(5, TimeUnit.SECONDS), futureB.get(5, TimeUnit.SECONDS))
            assertEquals(1, errors.size, "Exactly the cycle-closing waiter should fail fast")
            val deadlockMsg = errors.single().message.orEmpty()
            assertContains(deadlockMsg, "Deadlock detected")
            assertContains(deadlockMsg, SERIAL_1)
            assertContains(deadlockMsg, SERIAL_2)
            assertContains(deadlockMsg, "com.example.TestA#testAlpha")
            assertContains(deadlockMsg, "com.example.TestB#testBeta")

            // 2. Class-scoped holder + child method AB-BA deadlock fails fast even with unbounded
            // class waits (timeoutMs = null).
            val classHoldBarrier = CyclicBarrier(2)
            val classFutureA =
                pool.submit(
                    Callable {
                        lockManager.acquireAll(listOf(SERIAL_1), owner = classA).use {
                            classHoldBarrier.await(5, TimeUnit.SECONDS)
                            try {
                                lockManager
                                    .acquireAll(
                                        serials = listOf(SERIAL_2),
                                        owner = methodA,
                                        ancestorOwners = setOf(classA),
                                        timeoutMs = null,
                                    )
                                    .use {}
                                null
                            } catch (e: IllegalStateException) {
                                e
                            }
                        }
                    }
                )
            val classFutureB =
                pool.submit(
                    Callable {
                        lockManager.acquireAll(listOf(SERIAL_2), owner = classB).use {
                            classHoldBarrier.await(5, TimeUnit.SECONDS)
                            try {
                                lockManager
                                    .acquireAll(
                                        serials = listOf(SERIAL_1),
                                        owner = methodB,
                                        ancestorOwners = setOf(classB),
                                        timeoutMs = null,
                                    )
                                    .use {}
                                null
                            } catch (e: IllegalStateException) {
                                e
                            }
                        }
                    }
                )

            val classErrors =
                listOfNotNull(
                    classFutureA.get(5, TimeUnit.SECONDS),
                    classFutureB.get(5, TimeUnit.SECONDS),
                )
            assertEquals(1, classErrors.size)
            val classDeadlockMsg = classErrors.single().message.orEmpty()
            assertContains(classDeadlockMsg, "Deadlock detected")
            assertContains(classDeadlockMsg, "com.example.ClassA")
            assertContains(classDeadlockMsg, "com.example.ClassB")
            assertFalse(lockManager.isLocked(SERIAL_1))
            assertFalse(lockManager.isLocked(SERIAL_2))
        } finally {
            pool.shutdownNow()
            methodA.close()
            methodB.close()
            classA.close()
            classB.close()
            ownerA.close()
            ownerB.close()
        }
    }

    @Test
    fun deviceSerialLockManagerTimesOutWithHolderDetailsAndWaitsBehindClassScopedHolders() {
        val lockManager = DeviceSerialLockManager(defaultTimeoutMs = 100L)
        val classHolder =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = true,
                testClassName = "com.example.LongPerClassTest",
                testMethodName = null,
            )
        val childMethod =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.LongPerClassTest",
                testMethodName = "stepOne",
                parent = classHolder,
            )
        val waitingClass =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = true,
                testClassName = "com.example.WaitingClassTest",
                testMethodName = null,
            )
        val methodHolder =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.TestA",
                testMethodName = "testAlpha",
            )
        val waitingMethod =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.TestB",
                testMethodName = "testBeta",
            )
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        try {
            // 1. Waiting behind a class-scoped holder (even with a child method frame on top)
            // exceeds defaultTimeoutMs without timing out when no explicit property is set.
            val classLease = lockManager.acquireAll(listOf(SERIAL_1), owner = classHolder)
            val childLease =
                lockManager.acquireAll(
                    listOf(SERIAL_1),
                    owner = childMethod,
                    ancestorOwners = setOf(classHolder),
                )
            val releaseFuture =
                scheduler.schedule(
                    {
                        childLease.close()
                        classLease.close()
                    },
                    220L,
                    TimeUnit.MILLISECONDS,
                )
            lockManager.acquireAll(listOf(SERIAL_1), owner = waitingClass, timeoutMs = null).close()
            releaseFuture.get(5, TimeUnit.SECONDS)

            // 2. Waiting behind a method-level holder still times out at defaultTimeoutMs with
            // holder details.
            lockManager.acquireAll(listOf(SERIAL_1), owner = methodHolder).use {
                val err =
                    assertFailsWith<IllegalStateException> {
                        lockManager.acquireAll(
                            listOf(SERIAL_1),
                            owner = waitingMethod,
                            timeoutMs = null,
                        )
                    }
                val msg = err.message.orEmpty()
                assertContains(msg, "Timed out after 100ms")
                assertContains(msg, "$SERIAL_1 (held by com.example.TestA#testAlpha)")
                assertContains(msg, "requested by com.example.TestB#testBeta")
                assertContains(msg, DeviceSerialLockManager.PROP_DEVICE_LOCK_TIMEOUT_MS)
                assertFalse("consistent order" in msg)
            }

            // 3. Explicit PROP_DEVICE_LOCK_TIMEOUT_MS still bounds waits behind class holders.
            withDeviceProperties(DeviceSerialLockManager.PROP_DEVICE_LOCK_TIMEOUT_MS to "120") {
                lockManager.acquireAll(listOf(SERIAL_1), owner = classHolder).use {
                    val err =
                        assertFailsWith<IllegalStateException> {
                            lockManager.acquireAll(listOf(SERIAL_1), owner = waitingClass)
                        }
                    assertContains(err.message.orEmpty(), "Timed out after 120ms")
                    assertContains(
                        err.message.orEmpty(),
                        "$SERIAL_1 (held by com.example.LongPerClassTest)",
                    )
                }
            }
            assertFalse(lockManager.isLocked(SERIAL_1))
        } finally {
            scheduler.shutdownNow()
            waitingMethod.close()
            methodHolder.close()
            waitingClass.close()
            childMethod.close()
            classHolder.close()
        }
    }

    @Test
    fun deviceSerialLockTimeoutPropertyControlsWaitAndTestCaptureToStringFormatsNames() {
        val lockManager = DeviceSerialLockManager()
        val warnings = mutableListOf<String>()
        val lockLogger = Logger.getLogger(DeviceSerialLockManager::class.java.name)
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.level == Level.WARNING) warnings += record.message.orEmpty()
                }

                override fun flush() {}

                override fun close() {}
            }
        lockLogger.addHandler(handler)
        try {
            withDeviceProperties(DeviceSerialLockManager.PROP_DEVICE_LOCK_TIMEOUT_MS to "120") {
                assertEquals(120L, DeviceSerialLockManager.resolveTimeoutMs())
                lockManager.acquireAll(listOf(SERIAL_1), owner = "holder-owner").use {
                    val err =
                        assertFailsWith<IllegalStateException> {
                            lockManager.acquireAll(listOf(SERIAL_1), owner = "waiter-owner")
                        }
                    assertContains(err.message.orEmpty(), "Timed out after 120ms")
                    assertContains(err.message.orEmpty(), "$SERIAL_1 (held by holder-owner)")
                    assertContains(err.message.orEmpty(), "requested by waiter-owner")
                }

                // Suite properties take precedence over system properties.
                val suiteProps =
                    Properties().apply {
                        setProperty(DeviceSerialLockManager.PROP_DEVICE_LOCK_TIMEOUT_MS, "250")
                    }
                assertEquals(250L, DeviceSerialLockManager.resolveTimeoutMs(suiteProps))
            }

            // Invalid or non-positive values log a warning and fall back to DEFAULT_TIMEOUT_MS.
            for (bad in listOf("0", "-10", "abc", "   ")) {
                withDeviceProperties(DeviceSerialLockManager.PROP_DEVICE_LOCK_TIMEOUT_MS to bad) {
                    assertEquals(
                        DeviceSerialLockManager.DEFAULT_TIMEOUT_MS,
                        DeviceSerialLockManager.resolveTimeoutMs(),
                    )
                }
            }
            assertEquals(4, warnings.size)
        } finally {
            lockLogger.removeHandler(handler)
        }

        // TestExecutionCapture.toString() formats class/method names cleanly.
        val methodCapture =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = "com.example.BackupTest",
                testMethodName = "restoresData",
            )
        val classCapture =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = true,
                testClassName = "com.example.BackupTest",
                testMethodName = null,
            )
        val methodOnlyCapture =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = null,
                testMethodName = "restoresData",
            )
        val unnamedCapture =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = null,
                testMethodName = null,
            )
        try {
            assertEquals("com.example.BackupTest#restoresData", methodCapture.toString())
            assertEquals("com.example.BackupTest", classCapture.toString())
            assertEquals("restoresData", methodOnlyCapture.toString())
            assertTrue(unnamedCapture.toString().contains("TestExecutionCapture@"))
        } finally {
            methodCapture.close()
            classCapture.close()
            methodOnlyCapture.close()
            unnamedCapture.close()
        }
    }

    @Test
    fun constructorInjectionFailureFinalizesDetailRecordAndLogsOnStoreClose() =
        withSuiteSink { sink ->
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                when {
                    cmd == "pm clear $PACKAGE" -> shellOutput("Success\n")
                    cmd == "date +%s" -> shellOutput("1700000000\n")
                    cmd.startsWith("logcat ") -> shellOutput("E AppInit: constructor crash\n")
                    else -> null
                }
            }
            val extension = BackupRestoreExtension({ device.session }, sink)
            val testClass = childContext(context, CLASS_ID, suiteSink = sink)
            extension.beforeAll(testClass)
            val classBoundCapture = ActiveCaptureContext.currentThreadBound()

            var ctorFailure: Throwable? = null
            val test =
                createChildContext(
                    parent = testClass,
                    uniqueId = TEST_ID,
                    stores = stores,
                    failureProvider = { ctorFailure },
                    suiteSink = sink,
                    testClass = ConstructorInjectedTestClass::class.java,
                )
            val testStore = test.getStore(ExtensionContext.Namespace.GLOBAL) as FakeStore

            val ctor = ConstructorInjectedTestClass::class.java.declaredConstructors.single()
            val paramCtx = mock(ParameterContext::class.java)
            `when`(paramCtx.parameter).thenReturn(ctor.parameters[0])
            `when`(paramCtx.index).thenReturn(0)

            // JUnit resolves constructor parameter BEFORE beforeEach, then constructor throws,
            // skipping both beforeEach and afterEach and closing only the test's Store.
            extension.resolveParameter(paramCtx, test)
            val thrown = IllegalStateException("constructor body failed")
            ctorFailure = thrown
            testStore.closeAll()

            assertSame(classBoundCapture, ActiveCaptureContext.currentThreadBound())
            val record = sink.recordOf(test)
            assertEquals("Prepare", record.steps.single().name)
            assertFalse(record.steps.single().shared)
            val logcatFile =
                assertNotNull(sink.attachment(TEST_ID, "logcat-$FAKE_SERIAL.txt")).toFile()
            assertEquals("E AppInit: constructor crash\n", logcatFile.readText())
            assertContains(
                thrown.suppressed.map { it.toString() },
                "Device logs saved to $logcatFile",
            )

            extension.afterAll(testClass)
        }

    @Test
    fun perMethodConstructorFailureOnClassContextSavesUniqueDetailWithoutClassReportPollution() =
        withSuiteSink { sink ->
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                when {
                    cmd == "pm clear $PACKAGE" -> shellOutput("Failed\n", exitCode = 1)
                    cmd == "date +%s" -> shellOutput("1700000000\n")
                    cmd.startsWith("logcat ") -> shellOutput("E PmClear: failed in ctor\n")
                    else -> null
                }
            }
            val classPublished = LinkedHashMap<String, String>()
            val extension = BackupRestoreExtension({ device.session }, sink)
            val classCtx =
                createChildContext(
                    parent = context,
                    uniqueId = CLASS_ID,
                    stores = stores,
                    reportSink = classPublished,
                    suiteSink = sink,
                    testClass = ConstructorInjectedTestClass::class.java,
                )
            extension.beforeAll(classCtx)
            val classBoundCapture = ActiveCaptureContext.currentThreadBound()

            val ctor = ConstructorInjectedTestClass::class.java.declaredConstructors.single()
            val paramCtx = mock(ParameterContext::class.java)
            `when`(paramCtx.parameter).thenReturn(ctor.parameters[0])
            `when`(paramCtx.index).thenReturn(0)

            // 1. Preparation failure inside PER_METHOD constructor resolution on ClassContext:
            // JUnit skips beforeEach and invokes afterEach(methodContext) with prepErr, which
            // claims the pending capture and publishes androidx.report.* entries on methodContext.
            val prepErr =
                assertFailsWith<IOException> { extension.resolveParameter(paramCtx, classCtx) }
            assertSame(classBoundCapture, ActiveCaptureContext.currentThreadBound())
            val methodPublished = LinkedHashMap<String, String>()
            val methodCtx =
                createChildContext(
                    parent = classCtx,
                    uniqueId = TEST_ID,
                    stores = stores,
                    failureProvider = { prepErr },
                    reportSink = methodPublished,
                    suiteSink = sink,
                    testClass = ConstructorInjectedTestClass::class.java,
                )
            extension.afterEach(methodCtx)

            assertTrue(classPublished.keys.none { it.startsWith(BackupReportKeys.REPORT_PREFIX) })
            assertEquals("1", methodPublished[BackupReportKeys.SCHEMA_VERSION])
            val methodRecord = sink.recordOf(methodCtx)
            assertEquals("Prepare", methodRecord.steps.single().name)
            assertEquals("FAILED", methodRecord.steps.single().status)
            assertTrue(prepErr.suppressed.any { it.toString().startsWith("Device logs saved to ") })

            // 2. Preparation failure on ClassContext when afterEach never runs (unclaimed at
            // afterAll) saves fallback _ctor_ logcat and notices without polluting ClassContext.
            val unclaimedErr =
                assertFailsWith<IOException> { extension.resolveParameter(paramCtx, classCtx) }

            // 3. Precondition failure on ClassContext still publishes BackupRestore.errorCode,
            // without publishing method-level androidx.report.* entries onto ClassContext.
            device.stubOnlineDevices(FAKE_SERIAL to 30)
            assertFailsWith<IllegalStateException> {
                extension.resolveParameter(paramCtx, classCtx)
            }
            assertEquals(
                BackupErrorCode.UNSUPPORTED_API_LEVEL.name,
                classPublished[BackupReportKeys.ERROR_CODE],
            )
            assertTrue(classPublished.keys.none { it.startsWith(BackupReportKeys.REPORT_PREFIX) })
            assertTrue(sink.attachments(CLASS_ID).isEmpty())
            assertSame(classBoundCapture, ActiveCaptureContext.currentThreadBound())

            extension.afterAll(classCtx)
            val unclaimedLogNotice =
                unclaimedErr.suppressed
                    .map { it.toString() }
                    .first {
                        it.startsWith("Device logs saved to ")
                    }
            val unclaimedLogFile = File(unclaimedLogNotice.removePrefix("Device logs saved to "))
            assertTrue(unclaimedLogFile.isFile)
            assertTrue(
                unclaimedLogFile.parentFile.name.startsWith(
                    "${ConstructorInjectedTestClass::class.java.simpleName}-"
                )
            )
            assertTrue(unclaimedErr.suppressed.any { "Failed at Prepare" in it.toString() })
        }

    @Test
    fun perMethodCtorBodyFailureClaimedInAfterEachAndNestedPerMethodCtorsMergeIntoLeaf() =
        withSuiteSink { sink ->
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                when {
                    cmd == "pm clear $PACKAGE" -> shellOutput("Success\n")
                    cmd == "date +%s" -> shellOutput("1700000000\n")
                    cmd.startsWith("logcat ") -> shellOutput("E CtorBody: crashed after param 0\n")
                    else -> null
                }
            }
            val extension = BackupRestoreExtension({ device.session }, sink)
            val outerCtx =
                createChildContext(
                    parent = context,
                    uniqueId = CLASS_ID,
                    stores = stores,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass::class.java,
                )
            val outerCtor = OuterPerMethodCtorTestClass::class.java.declaredConstructors.single()
            val outerParamCtx = mock(ParameterContext::class.java)
            `when`(outerParamCtx.parameter).thenReturn(outerCtor.parameters[0])
            `when`(outerParamCtx.index).thenReturn(0)

            extension.beforeAll(outerCtx)

            // 1. Outer PER_METHOD constructor resolves param 0, then constructor body throws
            // before beforeEach runs; JUnit invokes afterEach(failMethodCtx) with ctorBodyErr.
            val failPublished = LinkedHashMap<String, String>()
            val ctorBodyErr = IllegalStateException("ctor body threw after param 0")
            val failTestId = "$CLASS_ID/[method:testOne()]"
            val failTestCtx =
                createChildContext(
                    parent = outerCtx,
                    uniqueId = failTestId,
                    stores = stores,
                    failureProvider = { ctorBodyErr },
                    reportSink = failPublished,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass::class.java,
                )
            extension.resolveParameter(outerParamCtx, outerCtx)
            extension.afterEach(failTestCtx)

            assertEquals("1", failPublished[BackupReportKeys.SCHEMA_VERSION])
            assertTrue(
                ctorBodyErr.suppressed.any { it.toString().startsWith("Device logs saved to ") }
            )

            // 2. @Nested inner class with PER_METHOD lifecycle where both outer and inner
            // constructors inject BackupRestoreController before beforeEach(leafCtx) runs.
            val nestedId = "$CLASS_ID/[nested-class:Inner]"
            val nestedCtx =
                createChildContext(
                    parent = outerCtx,
                    uniqueId = nestedId,
                    stores = stores,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass.Inner::class.java,
                )
            val innerCtor =
                OuterPerMethodCtorTestClass.Inner::class.java.declaredConstructors.single()
            val innerParamCtx = mock(ParameterContext::class.java)
            `when`(innerParamCtx.parameter).thenReturn(innerCtor.parameters[1])
            `when`(innerParamCtx.index).thenReturn(1)

            extension.beforeAll(nestedCtx)
            extension.resolveParameter(outerParamCtx, outerCtx)
            extension.resolveParameter(innerParamCtx, nestedCtx)

            val leafPublished = LinkedHashMap<String, String>()
            val leafId = "$nestedId/[method:nestedTest()]"
            val leafCtx =
                createChildContext(
                    parent = nestedCtx,
                    uniqueId = leafId,
                    stores = stores,
                    reportSink = leafPublished,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass.Inner::class.java,
                )
            extension.beforeEach(leafCtx)
            assertEquals(
                OuterPerMethodCtorTestClass.Inner::class.java.name,
                extension.captureOrNull(leafCtx)?.testClassName,
            )
            assertEquals("nestedTest", extension.captureOrNull(leafCtx)?.testMethodName)
            extension.afterEach(leafCtx)
            extension.afterAll(nestedCtx)
            extension.afterAll(outerCtx)

            assertEquals("1", leafPublished[BackupReportKeys.SCHEMA_VERSION])
            val leafRecord = sink.recordOf(leafCtx)
            assertEquals(listOf("Prepare", "Prepare"), leafRecord.steps.map { it.name })
            assertTrue(leafRecord.steps.none { it.shared })
            assertTrue(rootStore.storedValues.filterIsInstance<Path>().isEmpty())
        }

    @Test
    fun perMethodUnclaimedConstructorCaptureEvictsSilentlyWhenSuccessfulAndWritesLogsOnFailure() =
        withSuiteSink { sink ->
            var failPrepare = false
            device.stubOnlineDevices(FAKE_SERIAL to 34)
            device.onShell { cmd ->
                when {
                    cmd == "pm clear $PACKAGE" ->
                        if (failPrepare) shellOutput("Failed\n", exitCode = 1)
                        else shellOutput("Success\n")
                    cmd == "date +%s" -> shellOutput("1700000000\n")
                    cmd.startsWith("logcat ") -> shellOutput("E CtorBody: crashed after param 0\n")
                    else -> null
                }
            }
            val classPublished = LinkedHashMap<String, String>()
            val extension = BackupRestoreExtension({ device.session }, sink)
            val outerCtx =
                createChildContext(
                    parent = context,
                    uniqueId = CLASS_ID,
                    stores = stores,
                    reportSink = classPublished,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass::class.java,
                )
            extension.beforeAll(outerCtx)
            val outerCtor = OuterPerMethodCtorTestClass::class.java.declaredConstructors.single()
            val outerParamCtx = mock(ParameterContext::class.java)
            `when`(outerParamCtx.parameter).thenReturn(outerCtor.parameters[0])
            `when`(outerParamCtx.index).thenReturn(0)

            // 1. @Nested @TestInstance(PER_CLASS) inner class inside a PER_METHOD outer class:
            // JUnit instantiates the outer class (resolving outerController) and then runs
            // beforeAll(nestedPerClassCtx), which must evict the unclaimed pending capture
            // silently without pulling logcat or polluting ClassContext.
            val nestedPerClassId = "$CLASS_ID/[nested-class:NestedPerClass]"
            val nestedPerClassCtx =
                createChildContext(
                    parent = outerCtx,
                    uniqueId = nestedPerClassId,
                    stores = stores,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass.NestedPerClass::class.java,
                    lifecycle = TestInstance.Lifecycle.PER_CLASS,
                )
            extension.resolveParameter(outerParamCtx, outerCtx)
            extension.beforeAll(nestedPerClassCtx)

            assertEquals(0, device.commands.count { it.startsWith("logcat ") })
            assertTrue(rootStore.storedValues.filterIsInstance<Path>().isEmpty())
            val nestedBound = ActiveCaptureContext.currentThreadBound()
            assertNotNull(nestedBound)
            assertTrue(nestedBound.isShared)

            val nestedTestPublished = LinkedHashMap<String, String>()
            val nestedTestId = "$nestedPerClassId/[method:nestedTest()]"
            val nestedTestCtx =
                createChildContext(
                    parent = nestedPerClassCtx,
                    uniqueId = nestedTestId,
                    stores = stores,
                    reportSink = nestedTestPublished,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass.NestedPerClass::class.java,
                    lifecycle = TestInstance.Lifecycle.PER_CLASS,
                )
            extension.beforeEach(nestedTestCtx)
            extension.afterEach(nestedTestCtx)
            extension.afterAll(nestedPerClassCtx)

            // 2. Failed unclaimed attempt (pending.failure set) evicted by the next test's
            // constructor parameter saves its unique _ctor_ fallback logcat, while a successful
            // unclaimed attempt closes silently without leaking into the next test.
            failPrepare = true
            val evictedErr =
                assertFailsWith<IOException> { extension.resolveParameter(outerParamCtx, outerCtx) }
            failPrepare = false

            extension.resolveParameter(outerParamCtx, outerCtx)
            val test2Published = LinkedHashMap<String, String>()
            val test2Ctx =
                createChildContext(
                    parent = outerCtx,
                    uniqueId = TEST_ID,
                    stores = stores,
                    reportSink = test2Published,
                    suiteSink = sink,
                    testClass = OuterPerMethodCtorTestClass::class.java,
                )
            extension.resolveParameter(outerParamCtx, outerCtx)
            extension.beforeEach(test2Ctx)
            extension.afterEach(test2Ctx)
            extension.afterAll(outerCtx)

            assertTrue(classPublished.keys.none { it.startsWith(BackupReportKeys.REPORT_PREFIX) })
            assertTrue(sink.attachments(CLASS_ID).isEmpty())
            val evictedNotice =
                evictedErr.suppressed
                    .map { it.toString() }
                    .first {
                        it.startsWith("Device logs saved to ")
                    }
            val evictedLogcat = File(evictedNotice.removePrefix("Device logs saved to "))
            assertTrue(evictedLogcat.isFile)
            assertTrue(
                evictedLogcat.parentFile.name.startsWith(
                    "${OuterPerMethodCtorTestClass::class.java.simpleName}-"
                )
            )

            // Attempt 2 has only its own single Prepare step, and all collectors are unregistered.
            val test2Record = sink.recordOf(test2Ctx)
            assertEquals(listOf("Prepare"), test2Record.steps.map { it.name })
            assertEquals(0, HostLogManager.activeCollectorCountForTesting())
        }

    @Test
    fun reportPublishFailureNeverFailsPassingTestOrDropsDeviceLogsNotice() = withSuiteSink { sink ->
        stubDeviceLogs("E Backup: failure logcat\n")
        sink.onBeforePublish = { _, _ -> throw IOException("attachment dir unwritable") }
        val extension = BackupRestoreExtension({ device.session }, sink)
        val classCtx = childContext(context, CLASS_ID, suiteSink = sink)
        extension.beforeAll(classCtx)

        // 1. Passing test: attachment & entry publish failures never fail a passing test.
        val passId = "$CLASS_ID/[method:dummyMethod()]"
        val passCtx = childContext(classCtx, passId, suiteSink = sink)
        doThrow(RuntimeException("report sink down")).`when`(passCtx).publishReportEntry(anyMap())
        extension.beforeEach(passCtx)
        extension.track(passCtx, controller())
        extension.afterEach(passCtx)

        // 2. Failing test: when publishFile throws IOException, logcat falls back to temp dir
        // and DeviceLogsNotice still sticks even if publishReportEntry also throws.
        val failure = AssertionError("expected data to match")
        val failCtx = childContext(classCtx, TEST_ID, failure, suiteSink = sink)
        doThrow(RuntimeException("report sink down")).`when`(failCtx).publishReportEntry(anyMap())
        extension.beforeEach(failCtx)
        extension.track(failCtx, controller())
        extension.afterEach(failCtx)
        extension.afterAll(classCtx)

        val notice = failure.suppressed.single().toString()
        assertTrue(notice.startsWith("Device logs saved to "))
        val savedLog = File(notice.removePrefix("Device logs saved to "))
        assertTrue(savedLog.isFile)
        assertEquals("E Backup: failure logcat\n", savedLog.readText())
    }

    private class FakePrimaryMediaType(val value: String) {
        companion object {
            @JvmStatic fun parse(value: String): FakePrimaryMediaType = FakePrimaryMediaType(value)
        }
    }

    private class FakeJunit512MediaType(val value: String) {
        companion object {
            @JvmStatic
            fun parse(value: String): FakeJunit512MediaType = FakeJunit512MediaType(value)
        }
    }

    private class FakeJunit512Context(private val dir: Path) {
        var lastMediaType: FakeJunit512MediaType? = null
        var lastPrimaryMediaType: FakePrimaryMediaType? = null

        fun publishFile(
            name: String,
            mediaType: FakePrimaryMediaType,
            action: ThrowingConsumer<Path>,
        ) {
            lastPrimaryMediaType = mediaType
            action.accept(dir.resolve(name))
        }

        fun publishFile(
            name: String,
            mediaType: FakeJunit512MediaType,
            action: ThrowingConsumer<Path>,
        ) {
            lastMediaType = mediaType
            action.accept(dir.resolve(name))
        }
    }

    @BackupRestoreConfig(applicationId = "com.example.outer")
    @Isolation(IsolationPolicy.AUTOMATIC)
    private class AutomaticallyIsolatedConfiguredClass

    @BackupRestoreConfig(applicationId = PACKAGE)
    private class OuterPerMethodCtorTestClass(val outerController: BackupRestoreController) {
        inner class Inner(val innerController: BackupRestoreController)

        @TestInstance(TestInstance.Lifecycle.PER_CLASS) inner class NestedPerClass
    }

    @BackupRestoreConfig(applicationId = PACKAGE)
    private class TwoParamPerMethodCtorTestClass(
        @Device(serial = SERIAL_1) val source: BackupRestoreController,
        @Device(serial = SERIAL_2) val target: BackupRestoreController,
    )

    /**
     * Returns a child context of [parent] with [uniqueId] and a store of its own, for a test or a
     * test class that failed with [failure], unless it is null.
     */
    private fun childContext(
        parent: ExtensionContext,
        uniqueId: String,
        failure: Throwable? = null,
        suiteSink: TestSuiteReportSink? = null,
        testClass: Class<*> = ConfiguredTestClass::class.java,
    ): ExtensionContext =
        createChildContext(
            parent = parent,
            uniqueId = uniqueId,
            stores = stores,
            failureProvider = { failure },
            suiteSink = suiteSink,
            testClass = testClass,
        )

    /** Runs [block] with an in-memory JUnit report entry and file attachment sink. */
    private fun withSuiteSink(block: (TestSuiteReportSink) -> Unit) {
        val attachmentsDir = tempFolder.newFolder("attachments")
        withDeviceProperties { block(TestSuiteReportSink(attachmentsDir)) }
    }

    /** Makes [device] print [logs] for `logcat`, and a time for `date`. */
    private fun stubDeviceLogs(logs: String) {
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat ") -> shellOutput(logs)
                else -> null
            }
        }
    }

    /** Writes [inputs] to a properties file, as an Android Gradle Plugin test suite does. */
    private fun suitePropertiesFile(vararg inputs: Pair<String, String>): File {
        val properties = Properties()
        inputs.forEach { (name, value) -> properties.setProperty(name, value) }
        val file = tempFolder.newFile("input-parameters.properties")
        file.writer(Charsets.UTF_8).use { properties.store(it, "Input properties for test engine") }
        return file
    }

    private fun controller() = BackupRestoreControllerImpl(device.session, FAKE_SERIAL, 34, PACKAGE)

    /** Returns the method [name] of this class, whose [count] parameters are all controllers. */
    private fun controllerMethod(name: String, count: Int): Method =
        BackupRestoreExtensionTest::class
            .java
            .getDeclaredMethod(name, *Array(count) { BackupRestoreController::class.java })

    /**
     * Makes [device] install every APK, and list [installedPackages] for `pm list packages -f`.
     * Like the package manager, it gives the packages new paths on every install. It does not tell
     * the APKs apart, so every install moves both the app and its test APK.
     */
    private fun simulatePackageManager() {
        device.onShell { command ->
            when {
                command.startsWith("pm install ") -> {
                    for (pkg in listOf(PACKAGE, TEST_PACKAGE)) {
                        installedPackages[pkg] = "/data/app/~~${pmInstalls()}==/$pkg==/base.apk"
                    }
                    shellOutput("Success\n")
                }
                command == "pm list packages -f $PACKAGE" ->
                    shellOutput(
                        installedPackages.entries.joinToString("") { (pkg, path) ->
                            "package:$path=$pkg\n"
                        }
                    )
                else -> null
            }
        }
    }

    private fun pmInstalls() = device.commands.count { it.startsWith("pm install ") }

    private companion object {
        const val PACKAGE = "com.example.app"

        /** Serial numbers of online devices, in sorted order. */
        const val SERIAL_1 = "emulator-5554"
        const val SERIAL_2 = "emulator-5556"

        /** Prefix of the system properties that select devices. */
        const val DEVICE_PROPERTY = "androidx.test.backup.device"

        /** System property with the serial number of every device, or prefix of a binding. */
        const val SERIAL_PROPERTY = "$DEVICE_PROPERTY.serial"

        /** The package of the test APK, which AGP names after the app. */
        const val TEST_PACKAGE = "$PACKAGE.test"

        /** Test suite input with the application ID of the tested app. */
        const val TESTED_APPLICATION_ID = "com.android.junit.engine.tested.application.id"

        /** Test suite input with the comma-separated serial numbers selected by AGP. */
        const val AGP_SERIAL_IDS = "com.android.junit.engine.serial.ids"

        /** Stubs [session] with connected devices in arbitrary [DeviceState]s. */
        fun stubConnectedDevicesWithStates(
            session: AdbSession,
            vararg devices: Pair<String, DeviceState>,
        ) {
            val connectedList = devices.map { (serial, state) ->
                val info = DeviceInfo(serialNumber = serial, deviceState = state)
                mock(ConnectedDevice::class.java).also { cd ->
                    `when`(cd.session).thenReturn(session)
                    `when`(cd.deviceInfoFlow).thenReturn(MutableStateFlow(info))
                }
            }
            val tracker = mock(ConnectedDevicesTracker::class.java)
            `when`(tracker.session).thenReturn(session)
            `when`(tracker.connectedDevices)
                .thenReturn(
                    MutableStateFlow(ConnectedDeviceList(connectedList, StateFlowStatus.active))
                )
            `when`(session.connectedDevicesTracker).thenReturn(tracker)
        }

        /** Unique ID of a test class, and of a test method in it. */
        const val CLASS_ID = "[engine:junit-jupiter]/[class:com.example.BackupTest]"
        const val TEST_ID =
            "$CLASS_ID/[method:restoresData(androidx.test.backup.host.BackupRestoreController)]"

        /** The APKs of a test suite: the app, then the test APK. */
        val APKS = listOf(File("app-debug.apk"), File("app-debug-backupTest.apk"))

        /**
         * Returns the [ExtensionContext] of [testClass] itself, which has no test method, like the
         * one in which JUnit resolves the parameters of its constructor and `@BeforeAll` methods.
         */
        fun classContext(testClass: Class<*>): ExtensionContext {
            val context = mock(ExtensionContext::class.java)
            `when`(context.testClass).thenReturn(Optional.of(testClass))
            `when`(context.requiredTestClass).thenReturn(testClass)
            `when`(context.testMethod).thenReturn(Optional.empty())
            `when`(context.requiredTestMethod)
                .thenThrow(
                    PreconditionViolationException(
                        "Illegal state: required test method is not present in the current " +
                            "ExtensionContext"
                    )
                )
            return context
        }

        /** Returns the [ParameterContext] of the parameter of [method] at [index]. */
        fun parameterContext(method: Method, index: Int): ParameterContext {
            val context = mock(ParameterContext::class.java)
            `when`(context.parameter).thenReturn(method.parameters[index])
            `when`(context.index).thenReturn(index)
            return context
        }
    }
}

/**
 * Thread-safe test sink that records JUnit report entries (including per-batch step snapshots) and
 * file attachments per [ExtensionContext.uniqueId].
 */
internal class TestSuiteReportSink(private val rootDir: File) : FileAttachmentPublisher {
    private val entriesById = HashMap<String, LinkedHashMap<String, String>>()
    private val batchesById = HashMap<String, MutableList<Map<String, String>>>()
    private val attachmentsById = HashMap<String, LinkedHashMap<String, Path>>()

    @Volatile var onBeforePublish: ((ExtensionContext, String) -> Unit)? = null

    fun recordEntries(uniqueId: String, entries: Map<String, String>) {
        synchronized(this) {
            entriesById.getOrPut(uniqueId) { LinkedHashMap() }.putAll(entries)
            batchesById.getOrPut(uniqueId) { ArrayList() }.add(LinkedHashMap(entries))
        }
    }

    fun entries(uniqueId: String): Map<String, String> =
        synchronized(this) { LinkedHashMap(entriesById[uniqueId].orEmpty()) }

    fun batches(uniqueId: String): List<Map<String, String>> =
        synchronized(this) { batchesById[uniqueId]?.toList().orEmpty() }

    fun attachments(uniqueId: String): Map<String, Path> =
        synchronized(this) { LinkedHashMap(attachmentsById[uniqueId].orEmpty()) }

    fun attachment(uniqueId: String, fileName: String): Path? =
        synchronized(this) { attachmentsById[uniqueId]?.get(fileName) }

    fun recordOf(context: ExtensionContext): TestDetailRecord =
        TestDetailRecord.fromReportEntries(
            entries = entries(context.uniqueId),
            attachedFiles = attachments(context.uniqueId).values.toList(),
        )

    override fun publish(
        context: ExtensionContext,
        fileName: String,
        mediaType: String,
        writer: (Path) -> Unit,
    ): Path? {
        onBeforePublish?.invoke(context, fileName)
        val safeDirName =
            context.uniqueId.replace(Regex("[^A-Za-z0-9._-]+"), "_").takeLast(96).ifEmpty { "test" }
        val dir = rootDir.toPath().resolve(safeDirName)
        Files.createDirectories(dir)
        val target = dir.resolve(fileName)
        writer(target)
        synchronized(this) {
            attachmentsById.getOrPut(context.uniqueId) { LinkedHashMap() }[fileName] = target
        }
        return target
    }
}

/** Stores values in memory and closes [CloseableResource] entries in reverse insertion order. */
internal class FakeStore : ExtensionContext.Store {
    private val values = LinkedHashMap<Any, Any?>()

    /** Stored values in insertion order. */
    val storedValues: Collection<Any?>
        get() = synchronized(this) { ArrayList(values.values) }

    /** Closes stored [CloseableResource]s in reverse insertion order. */
    fun closeAll() {
        val snapshot = synchronized(this) { values.values.reversed() }
        snapshot.filterIsInstance<CloseableResource>().forEach { it.close() }
    }

    override fun get(key: Any): Any? = synchronized(this) { values[key] }

    override fun <V> get(key: Any, requiredType: Class<V>): V? =
        synchronized(this) { requiredType.cast(values[key]) }

    override fun <K, V> getOrComputeIfAbsent(key: K, defaultCreator: Function<K, V>): Any? =
        synchronized(this) { values.getOrPut(key as Any) { defaultCreator.apply(key) } }

    override fun <K, V> getOrComputeIfAbsent(
        key: K,
        defaultCreator: Function<K, V>,
        requiredType: Class<V>,
    ): V = synchronized(this) { requiredType.cast(getOrComputeIfAbsent(key, defaultCreator)) }

    override fun put(key: Any, value: Any?) {
        synchronized(this) { values[key] = value }
    }

    override fun remove(key: Any): Any? = synchronized(this) { values.remove(key) }

    override fun <V> remove(key: Any, requiredType: Class<V>): V? =
        synchronized(this) { requiredType.cast(values.remove(key)) }
}

/** Returns a mocked root [ExtensionContext] backed by [store]. */
internal fun contextWithRootStore(store: ExtensionContext.Store): ExtensionContext {
    val context = mock(ExtensionContext::class.java)
    `when`(context.root).thenReturn(context)
    `when`(context.uniqueId).thenReturn("[engine:junit-jupiter]")
    `when`(context.displayName).thenReturn("JUnit Jupiter")
    `when`(context.getStore(any())).thenReturn(store)
    `when`(context.testClass).thenReturn(Optional.empty())
    `when`(context.testMethod).thenReturn(Optional.empty())
    `when`(context.testInstanceLifecycle).thenReturn(Optional.empty())
    `when`(context.executionException).thenReturn(Optional.empty())
    return context
}

/**
 * Returns a mocked child [ExtensionContext] of [parent] with [testClass] and
 * [ExtensionContext.testMethod] stubbed from [uniqueId].
 */
internal fun createChildContext(
    parent: ExtensionContext,
    uniqueId: String,
    stores: MutableList<FakeStore>,
    failureProvider: () -> Throwable? = { null },
    reportSink: MutableMap<String, String>? = null,
    suiteSink: TestSuiteReportSink? = null,
    testClass: Class<*>? = null,
    lifecycle: TestInstance.Lifecycle = TestInstance.Lifecycle.PER_METHOD,
): ExtensionContext {
    val root = parent.root
    val store = FakeStore().also { stores += it }
    val ctx = mock(ExtensionContext::class.java)
    `when`(ctx.uniqueId).thenReturn(uniqueId)
    `when`(ctx.parent).thenReturn(Optional.of(parent))
    `when`(ctx.root).thenReturn(root)
    `when`(ctx.getStore(any())).thenReturn(store)
    `when`(ctx.testClass).thenReturn(Optional.ofNullable(testClass))
    if (testClass != null) {
        `when`(ctx.requiredTestClass).thenReturn(testClass)
    }
    val methodName = METHOD_SEGMENT_REGEX.find(uniqueId)?.groupValues?.get(1)
    if (methodName != null) {
        val method =
            testClass?.declaredMethods?.firstOrNull { it.name == methodName }
                ?: SharedStubTestMethods::class.java.declaredMethods.firstOrNull {
                    it.name == methodName
                }
                ?: error(
                    "Declare stub method '$methodName' in SharedStubTestMethods or ${testClass?.name}"
                )
        `when`(ctx.testMethod).thenReturn(Optional.of(method))
        `when`(ctx.requiredTestMethod).thenReturn(method)
    } else {
        `when`(ctx.testMethod).thenReturn(Optional.empty())
    }
    `when`(ctx.displayName).thenReturn(methodName ?: testClass?.simpleName ?: uniqueId)
    `when`(ctx.testInstanceLifecycle).thenReturn(Optional.of(lifecycle))
    `when`(ctx.executionException).thenAnswer { Optional.ofNullable(failureProvider()) }
    if (reportSink != null || suiteSink != null) {
        val acceptMap: (Map<String, String>) -> Unit = { map ->
            for ((k, v) in map) {
                if (k.isBlank() || v.isBlank()) {
                    throw PreconditionViolationException(
                        "ReportEntry key and value must not be blank: '$k'='$v'"
                    )
                }
            }
            if (reportSink != null) {
                synchronized(reportSink) { reportSink.putAll(map) }
            }
            suiteSink?.recordEntries(uniqueId, map)
        }
        doAnswer { inv ->
                val k = inv.getArgument<String>(0)
                val v = inv.getArgument<String>(1)
                acceptMap(mapOf(k to v))
                null
            }
            .`when`(ctx)
            .publishReportEntry(anyString(), anyString())
        doAnswer { inv ->
                @Suppress("UNCHECKED_CAST") val map = inv.getArgument<Map<String, String>>(0)
                acceptMap(map)
                null
            }
            .`when`(ctx)
            .publishReportEntry(anyMap())
    }
    return ctx
}

/**
 * Runs [block] with only [properties] set among backup and suite system properties.
 *
 * Restores any previously set system properties once [block] completes.
 */
internal fun withDeviceProperties(vararg properties: Pair<String, String>, block: () -> Unit) {
    val prefixes =
        listOf("androidx.test.backup.", "com.android.junit.engine.", "com.android.agp.test.")
    val previous =
        System.getProperties()
            .stringPropertyNames()
            .filter { key -> prefixes.any { key.startsWith(it) } }
            .associateWith { System.getProperty(it) }
    try {
        previous.keys.forEach { System.clearProperty(it) }
        properties.forEach { (name, value) -> System.setProperty(name, value) }
        block()
    } finally {
        System.getProperties()
            .stringPropertyNames()
            .filter { key -> prefixes.any { key.startsWith(it) } }
            .forEach { System.clearProperty(it) }
        properties.forEach { (name, _) -> System.clearProperty(name) }
        previous.forEach { (name, value) -> System.setProperty(name, value) }
    }
}

private val METHOD_SEGMENT_REGEX = Regex("""\[(?:method|test-template):([^(]+)\(""")

@Suppress("unused")
private object SharedStubTestMethods {
    fun restoresData() {}

    fun dummyMethod() {}

    fun testSessionTokenRestored() {}

    fun testDraftsRestored() {}

    fun testOne() {}

    fun testTwo() {}

    fun setupFails() {}

    fun bmgrInitFails() {}

    fun backupRejected() {}

    fun actionFailure() {}

    fun emptyStorages() {}

    fun nestedTest() {}

    fun passingAfterSharedBackup() {}

    fun postRestoreCleanupFails() {}

    fun midFlowUninstallFails() {}
}
