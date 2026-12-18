/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.xr.runtime

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.kruth.assertThrows
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.runtime.interfaces.XrFlags as XrFlagsInterface
import androidx.xr.runtime.internal.ApkCheckAvailabilityErrorException
import androidx.xr.runtime.internal.ApkCheckAvailabilityInProgressException
import androidx.xr.runtime.internal.JxrRuntime
import androidx.xr.runtime.testing.SessionTestRule
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class SessionTest {
    private lateinit var underTest: Session
    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var testDispatcher: TestDispatcher
    @Rule @JvmField val sessionTestRule = SessionTestRule()

    @Before
    fun setUp() {
        testDispatcher = StandardTestDispatcher()
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.get()

        val shadowApplication = shadowOf(activity.application)
        StubPerceptionRuntime.TestPermissions.forEach { permission ->
            shadowApplication.grantPermissions(permission)
        }

        StubPerceptionRuntimeFactory.hasCreatePermission = true
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    @After
    fun tearDown() {
        if (activity.lifecycle.currentState != Lifecycle.State.DESTROYED) {
            activityController.destroy()
        }
        XrFlags.resetForTesting()
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    @Test
    fun create_syncsAndFreezesXrFlags() {
        XrFlags.isLegacyOpenXrEnabled = false
        XrFlags.isSpatialEntitiesEnabled = true
        activityController.create()

        runBlocking { Session.create(context = activity) }

        assertThat(XrFlagsInterface.instance.isLegacyOpenXrEnabled)
            .isEqualTo(XrFlags.isLegacyOpenXrEnabled)
        assertThat(XrFlagsInterface.instance.isSpatialEntitiesEnabled)
            .isEqualTo(XrFlags.isSpatialEntitiesEnabled)
    }

    @Test
    fun create_returnsSuccessResultWithNonNullSession() {
        activityController.create()

        val result = runBlocking { Session.create(context = activity) }

        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)

        val session = (result as SessionCreateSuccess).session
        assertThat(session).isNotNull()
        assertThat(session.lifecycleOwner).isEqualTo(activity)
    }

    @Test
    fun create_setsLifecycleToInitialized() {
        activityController.create()

        underTest = createSession()

        val stubRuntime = getStubRuntime()
        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.INITIALIZED)
    }

    @Test
    fun create_initializesStateExtender() {
        activityController.create()

        underTest = createSession()

        val stateExtender = underTest.stateExtenders.last() as StubStateExtender
        assertThat(stateExtender.isInitialized).isTrue()
    }

    @Test
    fun init_initializesSessionConnector() {
        activityController.create()
        val sessionConnector = StubScene()

        underTest =
            Session(
                activity,
                sessionConnectors = listOf(sessionConnector),
                runtimes = listOf(StubPerceptionRuntime()),
                lifecycleOwner = activity,
            )

        assertThat(sessionConnector.isInitialized).isTrue()
        assertThat(sessionConnector.initializedRuntimes).isEqualTo(underTest.runtimes)
    }

    @Test
    fun create_withApplicationContext_returnsSuccessResultWithNonNullSession() {
        activityController.create()

        val context = activity.applicationContext
        val result = runBlocking {
            Session.create(
                context = context,
                coroutineContext = testDispatcher,
                lifecycleOwner = activity,
            )
        }

        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        assertThat((result as SessionCreateSuccess).session).isNotNull()
    }

    @Test
    fun create_withActivityAndNoSceneRuntime_doesNotAttachScene() {
        activityController.create()

        underTest = createSession()

        assertThat(underTest.runtimes).isNotEmpty()
        assertThat(underTest.sessionConnectors).isEmpty()
    }

    @Test
    fun create_withApplicationContext_doesNotAttachScene() {
        activityController.create()

        val result = runBlocking {
            Session.create(
                context = activity.applicationContext,
                coroutineContext = testDispatcher,
                lifecycleOwner = activity,
            )
        }

        val session = (result as SessionCreateSuccess).session
        assertThat(session.sessionConnectors).isEmpty()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun create_onWorkerThread_returnsSuccessResultWithNonNullSession() = runTest {
        activityController.create()

        val result =
            withContext(StandardTestDispatcher(testScheduler)) {
                Session.create(context = activity)
            }

        val session = (result as SessionCreateSuccess).session

        assertThat(session).isNotNull()
        assertThat(session.lifecycleOwner).isEqualTo(activity)
    }

    @Test
    fun create_whenSessionExistsWithDifferentLifecycleOwner_throwsIllegalStateException() =
        runTest {
            activityController.create()
            val sessionResult = Session.create(context = activity, lifecycleOwner = activity)
            assertThat(sessionResult).isInstanceOf(SessionCreateSuccess::class.java)

            val differentOwner =
                object : LifecycleOwner {
                    override val lifecycle: Lifecycle = activity.lifecycle
                }

            assertThrows<IllegalStateException> {
                Session.create(context = activity, lifecycleOwner = differentOwner)
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun create_success_registersLifecycleObserver() = runTest {
        activityController.create()
        val lifecycleRegistry = activity.lifecycle as LifecycleRegistry
        val initialObserverCount = lifecycleRegistry.observerCount

        val result = Session.create(context = activity)

        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        assertThat(lifecycleRegistry.observerCount).isEqualTo(initialObserverCount + 1)
    }

    /**
     * Tests in-flight cancellation during Session creation.
     *
     * In-flight cancellation occurs when the calling coroutine scope is cancelled (e.g. via
     * timeout, parent scope cancellation, or sibling failure) while Session.create is actively
     * executing.
     *
     * To deterministically simulate in-flight cancellation, we intercept the Lifecycle.addObserver
     * call to cancel the calling coroutine's Job at the exact moment the observer is attached.
     *
     * Because observer registration executes under `MainExecutorDispatcher.immediate +
     * NonCancellable`, the observer is added to the LifecycleRegistry. Upon exiting the
     * NonCancellable block, `currentCoroutineContext().ensureActive()` detects the cancellation and
     * throws a CancellationException.
     *
     * This test verifies that Session.create's try-catch block intercepts the
     * CancellationException, deterministically calls `session.destroy()` to remove the observer
     * from the LifecycleRegistry, and re-throws the CancellationException without leaking any
     * observers.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun create_whenCancelledDuringCreation_doesNotLeakLifecycleObserver() = runTest {
        activityController.create()

        val job = Job()
        val customLifecycleOwner =
            object : LifecycleOwner {
                val registry = LifecycleRegistry(this)
                override val lifecycle =
                    object : Lifecycle() {
                        override val currentState: State
                            get() = registry.currentState

                        override fun addObserver(observer: LifecycleObserver) {
                            registry.addObserver(observer)
                            // Simulate in-flight cancellation occurring while Session.create is
                            // actively attaching observers.
                            job.cancel()
                        }

                        override fun removeObserver(observer: LifecycleObserver) {
                            registry.removeObserver(observer)
                        }
                    }
            }
        customLifecycleOwner.registry.currentState = Lifecycle.State.CREATED

        assertThrows<CancellationException> {
            withContext(job) {
                Session.create(context = activity, lifecycleOwner = customLifecycleOwner)
            }
        }

        // Verify that the observer attached during NonCancellable execution was cleanly removed by
        // session.destroy().
        assertThat(customLifecycleOwner.registry.observerCount).isEqualTo(0)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun create_withDistinctLifecycleOwner_success_registersObserversOnBoth() = runTest {
        activityController.create()
        val activityLifecycle = activity.lifecycle as LifecycleRegistry
        val customLifecycleOwner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }
        customLifecycleOwner.lifecycle.currentState = Lifecycle.State.CREATED

        val initialActivityObservers = activityLifecycle.observerCount
        val initialCustomObservers = customLifecycleOwner.lifecycle.observerCount

        val result = Session.create(context = activity, lifecycleOwner = customLifecycleOwner)

        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        assertThat(customLifecycleOwner.lifecycle.observerCount)
            .isEqualTo(initialCustomObservers + 1)
        assertThat(activityLifecycle.observerCount).isEqualTo(initialActivityObservers + 1)
    }

    /**
     * Tests in-flight cancellation when Session is created with a distinct LifecycleOwner.
     *
     * When context is an Activity (LifecycleOwner) and a distinct LifecycleOwner is provided,
     * Session.create registers observers on BOTH the custom LifecycleOwner and the host Activity
     * context.
     *
     * This test verifies that when in-flight cancellation occurs during creation:
     * 1. Cancellation is detected immediately after Main dispatch.
     * 2. `session.destroy()` is executed in the catch block.
     * 3. Observers on BOTH the custom LifecycleOwner AND the host Activity context are cleanly
     *    detached without leakage.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun create_withDistinctLifecycleOwner_whenCancelledDuringCreation_doesNotLeakObserversOnEither() =
        runTest {
            activityController.create()
            val activityLifecycle = activity.lifecycle as LifecycleRegistry
            val initialActivityObservers = activityLifecycle.observerCount

            val job = Job()
            val customLifecycleOwner =
                object : LifecycleOwner {
                    val registry = LifecycleRegistry(this)
                    override val lifecycle =
                        object : Lifecycle() {
                            override val currentState: State
                                get() = registry.currentState

                            override fun addObserver(observer: LifecycleObserver) {
                                registry.addObserver(observer)
                                // Simulate in-flight cancellation occurring while Session.create is
                                // actively attaching observers.
                                job.cancel()
                            }

                            override fun removeObserver(observer: LifecycleObserver) {
                                registry.removeObserver(observer)
                            }
                        }
                }
            customLifecycleOwner.registry.currentState = Lifecycle.State.CREATED

            assertThrows<CancellationException> {
                withContext(job) {
                    Session.create(context = activity, lifecycleOwner = customLifecycleOwner)
                }
            }

            // Verify neither the custom LifecycleOwner nor the host Activity leaked any observers.
            assertThat(customLifecycleOwner.registry.observerCount).isEqualTo(0)
            assertThat(activityLifecycle.observerCount).isEqualTo(initialActivityObservers)
        }

    @Test
    fun create_withActivityAndLifecycleOwner_usesProvidedLifecycleOwner() {
        activityController.create()
        val customLifecycleOwner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }

        val result = runBlocking {
            Session.create(context = activity, lifecycleOwner = customLifecycleOwner)
        }

        val session = (result as SessionCreateSuccess).session
        assertThat(session.lifecycleOwner).isEqualTo(customLifecycleOwner)
    }

    @Test
    fun create_withActivityAndCoroutineContext_returnsSuccessResultWithNonNullSession() {
        activityController.create()

        val result = runBlocking {
            Session.create(context = activity, coroutineContext = testDispatcher)
        }

        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        val session = (result as SessionCreateSuccess).session
        assertThat(session).isNotNull()
        assertThat(session.coroutineScope.coroutineContext[ContinuationInterceptor])
            .isEqualTo(testDispatcher)
    }

    @Test
    fun create_permissionNotGranted_throwsSecurityException() {
        val shadowApplication = shadowOf(activity.application)
        shadowApplication.denyPermissions(Manifest.permission.CAMERA)
        StubPerceptionRuntimeFactory.hasCreatePermission = false

        activityController.create()

        assertFailsWith<SecurityException> { runBlocking { Session.create(context = activity) } }
    }

    @Test
    fun create_arcoreNotInstalledException_returnsApkRequiredResult() {
        sessionTestRule.createResult = SessionCreateApkRequired(ARCORE_PACKAGE_NAME)
        activityController.create()

        val result = runBlocking { Session.create(context = activity) }

        assertThat(result).isInstanceOf(SessionCreateApkRequired::class.java)
        assertThat((result as SessionCreateApkRequired).requiredApk).isEqualTo(ARCORE_PACKAGE_NAME)
    }

    @Test
    fun create_arcoreUnsupportedDeviceException_returnsUnsupportedDeviceResult() {
        sessionTestRule.createResult = SessionCreateUnsupportedDevice()
        activityController.create()

        val result = runBlocking { Session.create(context = activity) }

        assertThat(result).isInstanceOf(SessionCreateUnsupportedDevice::class.java)
    }

    @Test
    fun create_arcoreCheckAvailabilityInProgressException_returnsApkRequiredResult() {
        StubPerceptionRuntimeFactory.lifecycleCreateException =
            ApkCheckAvailabilityInProgressException(ARCORE_PACKAGE_NAME)
        activityController.create()

        val result = runBlocking { Session.create(context = activity) }

        assertThat(result).isInstanceOf(SessionCreateApkRequired::class.java)
        assertThat((result as SessionCreateApkRequired).requiredApk).isEqualTo(ARCORE_PACKAGE_NAME)
    }

    @Test
    fun create_arcoreCheckAvailabilityErrorException_returnsApkRequiredResult() {
        StubPerceptionRuntimeFactory.lifecycleCreateException =
            ApkCheckAvailabilityErrorException(ARCORE_PACKAGE_NAME)
        activityController.create()

        val result = runBlocking { Session.create(context = activity) }

        assertThat(result).isInstanceOf(SessionCreateApkRequired::class.java)
        assertThat((result as SessionCreateApkRequired).requiredApk).isEqualTo(ARCORE_PACKAGE_NAME)
    }

    @Test
    fun create_onDestroyedActivity_throwsIllegalStateException() {
        activityController.create().destroy()

        val exception =
            assertFailsWith<IllegalStateException> {
                runBlocking { Session.create(context = activity) }
            }
        assertThat(exception)
            .hasMessageThat()
            .isEqualTo("Cannot create a new session on a destroyed lifecycleOwner.")
    }

    @Test
    fun create_runtimesStartWithDefaultConfig() {
        activityController.create().start()
        underTest = createSession()

        underTest.runtimes.forEach { assertThat(it.config).isEqualTo(Session.DEFAULT_CONFIG) }
    }

    @Test
    fun configure_destroyed_throwsIllegalStateException() {
        activityController.create().start().resume()
        underTest = createSession()
        activityController.destroy()

        assertFailsWith<IllegalStateException> { underTest.configure(Config.Builder().build()) }
    }

    @Test
    fun configure_returnsSuccessAndChangesConfig() {
        activityController.create().start().resume()
        underTest = createSession()

        val newConfig =
            Config.Builder()
                .setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL)
                .setAugmentedObjectCategories(setOf(AugmentedObjectCategory.MOUSE))
                .setHandTracking(HandTrackingMode.BOTH)
                .setDeviceTracking(DeviceTrackingMode.SPATIAL)
                .setDepthEstimation(DepthEstimationMode.SMOOTH_AND_RAW)
                .setAnchorPersistence(AnchorPersistenceMode.LOCAL)
                .setQrCodeTracking(QrCodeTrackingMode.DYNAMIC)
                .build()

        val result = underTest.configure(newConfig)

        assertThat(result).isInstanceOf(SessionConfigureSuccess::class.java)
        assertThat(underTest.config).isEqualTo(newConfig)
    }

    @Test
    fun configure_permissionNotGranted_throwsSecurityException() {
        activityController.create().start().resume()
        underTest = createSession()
        val stubRuntime = getStubRuntime()

        val currentConfig = underTest.config
        stubRuntime.hasMissingPermission = true

        assertFailsWith<SecurityException> {
            underTest.configure(
                Config.Builder(currentConfig)
                    .setDepthEstimation(DepthEstimationMode.SMOOTH_AND_RAW)
                    .setFaceTracking(FaceTrackingMode.MESHES)
                    .build()
            )
        }
        assertThat(underTest.config).isEqualTo(currentConfig)
    }

    @Test
    fun configure_unsupportedMode_throwsUnsupportedOperationException() {
        activityController.create().start().resume()
        underTest = createSession()

        val stubRuntime = getStubRuntime()

        val currentConfig = underTest.config
        stubRuntime.shouldSupportPlaneTracking = false

        assertFailsWith<UnsupportedOperationException> {
            underTest.configure(
                Config.Builder(currentConfig)
                    .setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL)
                    .build()
            )
        }
        assertThat(underTest.config).isEqualTo(currentConfig)
    }

    @Test
    fun configure_unsupportedImageMode_returnsConfigurationNotSupportedResult() {
        activityController.create().start().resume()
        underTest = createSession()
        val stubRuntime = getStubRuntime()

        val currentConfig = underTest.config
        stubRuntime.shouldSupportImageTracking = false

        assertFailsWith<UnsupportedOperationException> {
            underTest.configure(
                Config.Builder(currentConfig)
                    .setAugmentedImageDatabase(
                        AugmentedImageDatabase().apply {
                            addAugmentedImageDatabaseEntry(
                                mode = AugmentedImageDatabaseEntryMode.DYNAMIC,
                                bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
                            )
                        }
                    )
                    .build()
            )
        }
        assertThat(underTest.config).isEqualTo(currentConfig)
    }

    @Test
    fun configure_unsupportedQrCodeMode_returnsConfigurationNotSupportedResult() {
        activityController.create().start().resume()
        underTest = createSession()
        val stubRuntime = getStubRuntime()

        val currentConfig = underTest.config
        stubRuntime.shouldSupportQrCodeTracking = false

        assertFailsWith<UnsupportedOperationException> {
            underTest.configure(
                Config.Builder().setQrCodeTracking(QrCodeTrackingMode.DYNAMIC).build()
            )
        }
        assertThat(underTest.config).isEqualTo(currentConfig)
    }

    @Test
    fun configure_faceTrackingNotCalibrated_returnsSessionConfigureCalibrationRequire() {
        sessionTestRule.configureResult =
            SessionConfigureCalibrationRequired(
                RequiredCalibrationType.REQUIRED_CALIBRATION_TYPE_FACE_TRACKING
            )
        activityController.create().start().resume()
        underTest = createSession()

        val result = underTest.configure(Config.Builder().build())

        assertThat(result).isInstanceOf(SessionConfigureCalibrationRequired::class.java)
        assertThat((result as SessionConfigureCalibrationRequired).calibrationType)
            .isEqualTo(RequiredCalibrationType.REQUIRED_CALIBRATION_TYPE_FACE_TRACKING)
    }

    @Test
    fun configure_missingDependency_returnsSessionConfigureLibraryNotLinked() {
        activityController.create().start().resume()
        underTest = createSession()
        sessionTestRule.configureResult = SessionConfigureLibraryNotLinked(ARCORE_PACKAGE_NAME)

        val result = underTest.configure(Config.Builder().build())

        assertThat(result).isInstanceOf(SessionConfigureLibraryNotLinked::class.java)
        assertThat((result as SessionConfigureLibraryNotLinked).libraryName)
            .isEqualTo(ARCORE_PACKAGE_NAME)
    }

    @Test
    fun configure_runtimeConfigureFailure_rollsBackConfiguration() {
        val runtime1 =
            object : JxrRuntime {
                override var config = Session.DEFAULT_CONFIG

                override fun configure(config: Config) {
                    this.config = config
                }
            }
        val runtime2 =
            object : JxrRuntime {
                override var config = Session.DEFAULT_CONFIG

                override fun configure(config: Config) {
                    if (config.planeTracking == PlaneTrackingMode.HORIZONTAL_AND_VERTICAL) {
                        throw RuntimeException()
                    }
                }
            }
        val underTest =
            Session(
                activity,
                runtimes = listOf(runtime1, runtime2),
                coroutineScope = kotlinx.coroutines.test.TestScope(testDispatcher),
                lifecycleOwner = activity,
            )
        activity.lifecycle.addObserver(underTest.lifecycleObserver)
        activityController.create().start().resume()

        val initialConfig = Config.Builder().setPlaneTracking(PlaneTrackingMode.DISABLED).build()
        underTest.configure(initialConfig)

        assertThrows<RuntimeException> {
            underTest.configure(
                Config.Builder(underTest.config)
                    .setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL)
                    .build()
            )
        }
        assertThat(runtime1.config).isEqualTo(initialConfig)
        assertThat(runtime2.config).isEqualTo(initialConfig)
    }

    @Test
    fun resume_returnsSuccessAndSetsLifecycleToResumed() {
        activityController.create().start()
        underTest = createSession()

        activityController.resume()

        val stubRuntime = getStubRuntime()

        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.RESUMED)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun update_emitsUpdatedState() =
        runTest(testDispatcher) {
            activityController.create().start()
            underTest = createSession(coroutineDispatcher = testDispatcher)
            val stubRuntime = getStubRuntime()

            val timeSource = stubRuntime.timeSource
            val expectedDuration = 100.milliseconds
            val initialTimeMark = underTest.state.value.timeMark

            underTest.configure(underTest.config)
            activityController.resume()
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()
            val beforeTimeMark = underTest.state.value.timeMark
            check(beforeTimeMark != initialTimeMark)
            activityController.pause()
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()
            timeSource += expectedDuration

            stubRuntime.allowOneMoreCallToUpdate()
            activityController.resume()
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()

            val afterTimeMark = underTest.state.value.timeMark
            val actualDuration = afterTimeMark - beforeTimeMark
            assertThat(actualDuration).isEqualTo(expectedDuration)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun update_extendsState() =
        runTest(testDispatcher) {
            activityController.create().start()
            underTest = createSession(coroutineDispatcher = testDispatcher)

            underTest.configure(underTest.config)
            activityController.resume() // Triggers update
            advanceUntilIdle()

            val stateExtender = underTest.stateExtenders.last() as StubStateExtender
            assertThat(stateExtender.extended).isNotEmpty()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun resume_withoutConfigure_doesNotTriggerUpdateLoop() =
        runTest(testDispatcher) {
            activityController.create().start()
            underTest = createSession(coroutineDispatcher = testDispatcher)

            val initialTimeMark = underTest.state.value.timeMark
            activityController.resume()
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()

            val beforeConfigTimeMark = underTest.state.value.timeMark
            assertThat(beforeConfigTimeMark).isEqualTo(initialTimeMark)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun configure_whileResumed_startsUpdateLoop() =
        runTest(testDispatcher) {
            activityController.create().start()
            underTest = createSession(coroutineDispatcher = testDispatcher)

            val initialTimeMark = underTest.state.value.timeMark
            activityController.resume()
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()
            underTest.configure(underTest.config)
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()

            val afterConfigTimeMark = underTest.state.value.timeMark
            assertThat(afterConfigTimeMark).isNotEqualTo(initialTimeMark)
        }

    @Test
    fun pause_setsLifecycleToPaused() {
        activityController.create().start().resume()
        underTest = createSession()

        activityController.pause()

        val stubRuntime = getStubRuntime()
        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.PAUSED)
    }

    @Test
    fun destroy_initialized_setsLifecycleToStopped() {
        activityController.create() // Session is created here
        underTest = createSession()

        activityController.destroy() // Triggers session destroy

        val stubRuntime = getStubRuntime()
        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.DESTROYED)
    }

    @Test
    fun destroy_resumed_setsLifecycleToDestroyed() {
        activityController.create().start().resume()
        underTest = createSession()

        activityController.destroy()

        val stubRuntime = getStubRuntime()
        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.DESTROYED)
    }

    fun destroy_withMultiple_doesNotSetFinalActivity() {
        val activityController2 = Robolectric.buildActivity(ComponentActivity::class.java)
        val secondActivity = activityController2.get()

        createSession()
        (runBlocking {
                Session.create(context = secondActivity!!, coroutineContext = testDispatcher)
            }
                as SessionCreateSuccess)
            .session
        activityController.create().start().resume()
        activityController2.create().start().resume()

        // Destroy the session while the other session is still active.
        activityController.destroy()

        val stubRuntime = getStubRuntime()
        // This should not be stopped because there is still an active activity, but it will update
        // to PAUSED.
        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.PAUSED)

        // Destroy the second session to clean up the static activity map.
        activityController2.destroy()
    }

    @Test
    fun destroy_lastDestroyed_setFinalActivityTrue() {
        val activityController2 = Robolectric.buildActivity(ComponentActivity::class.java)
        val secondActivity = activityController2.get()
        underTest = createSession()
        (runBlocking {
                Session.create(context = secondActivity!!, coroutineContext = testDispatcher)
            }
                as SessionCreateSuccess)
            .session
        activityController2.create().start().resume()
        activityController2.destroy()
        activityController.create().start().resume()

        // Destroy the session after the other session was destroyed.
        activityController.destroy()

        val stubRuntime = getStubRuntime()
        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.DESTROYED)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun destroy_cancelsCoroutineScope() =
        runTest(testDispatcher) {
            activityController.create().start().resume()
            underTest = createSession(coroutineDispatcher = testDispatcher)
            val job = underTest.coroutineScope.launch { delay(12.hours) }

            activityController.destroy()
            advanceUntilIdle()

            assertThat(job.isCancelled).isTrue()
        }

    @Test
    fun destroy_activityDestroyedWithCustomLifecycleOwner_setsLifecycleToDestroyed() {
        activityController.create().start().resume()
        val lifecycleOwner =
            object : LifecycleOwner {
                override val lifecycle: Lifecycle
                    get() = LifecycleRegistry(this)
            }
        underTest =
            (runBlocking { Session.create(context = activity, lifecycleOwner = lifecycleOwner) }
                    as SessionCreateSuccess)
                .session

        activityController.destroy()

        val stubRuntime = getStubRuntime()
        assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.DESTROYED)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun destroy_whenLockHeld_stillDestroysRuntimes() =
        runTest(testDispatcher) {
            activityController.create().start().resume()
            underTest = createSession(coroutineDispatcher = testDispatcher)
            underTest.configure(underTest.config)

            val stubRuntime = getStubRuntime()

            // Start the update loop. It will block on the second update (due to the semaphore
            // in StubPerceptionRuntime) while holding the Session's configurationMutex.
            advanceUntilIdle()

            // Trigger Session.destroy(). The pause() call internally cancels the updateJob,
            // but the testDispatcher will not process the cancellation inline. Because the
            // cancellation is queued, the lock is still held when destroy() uses tryLock().
            // Thus, destroy() queues a fallback coroutine to clean up later.
            activityController.pause().stop().destroy()

            // Verify that the runtime is not destroyed yet because the fallback coroutine is queued
            // and the lock hasn't been released by the cancelled updateJob.
            assertThat(stubRuntime.state).isNotEqualTo(StubPerceptionRuntime.State.DESTROYED)

            // Advance the testDispatcher to process the updateJob's cancellation, which will
            // unlock the configurationMutex.
            advanceUntilIdle()

            // Finally, pump the MainLooper to allow the queued fallback coroutine to acquire the
            // lock and execute destroyRuntimes().
            ShadowLooper.idleMainLooper()

            assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.DESTROYED)
        }

    @Test
    fun destroy_closesSessionConnector() {
        activityController.create()
        val sessionConnector = StubScene()
        underTest =
            Session(
                activity,
                sessionConnectors = listOf(sessionConnector),
                coroutineScope = kotlinx.coroutines.test.TestScope(testDispatcher),
                lifecycleOwner = activity,
            )
        activity.lifecycle.addObserver(underTest.lifecycleObserver)

        activityController.destroy()

        assertThat(sessionConnector.isClosed).isTrue()
    }

    @Test
    fun destroy_closesSessionExtender() {
        activityController.create()
        underTest = createSession()
        val stateExtender = getStubStateExtender()

        activityController.destroy()

        assertThat(stateExtender.isClosed).isTrue()
    }

    @Test
    fun destroy_callsCleanupsInReverseOrder() {
        val callOrder = mutableListOf<String>()
        val runtime1 =
            object : JxrRuntime {
                override val config = Session.DEFAULT_CONFIG

                override fun destroy() {
                    callOrder.add("runtime1")
                }
            }
        val runtime2 =
            object : JxrRuntime {
                override val config = Session.DEFAULT_CONFIG

                override fun destroy() {
                    callOrder.add("runtime2")
                }
            }
        val connector1 =
            object : SessionConnector {
                override fun initialize(runtimes: List<JxrRuntime>) {}

                override fun close() {
                    callOrder.add("connector1")
                }
            }
        val extender1 =
            object : StateExtender {
                override fun initialize(runtimes: List<JxrRuntime>) {}

                override suspend fun extend(coreState: CoreState) {}

                override fun close() {
                    callOrder.add("extender1")
                }
            }
        val session =
            Session(
                activity,
                listOf(extender1),
                listOf(connector1),
                listOf(runtime1, runtime2),
                kotlinx.coroutines.test.TestScope(testDispatcher),
                activity,
            )
        activity.lifecycle.addObserver(session.lifecycleObserver)

        activityController.create().start().resume().pause().stop().destroy()

        assertThat(callOrder)
            .containsExactly("connector1", "extender1", "runtime2", "runtime1")
            .inOrder()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun create_lifecycleOwnerDestroyedBeforeRegistration_destroysSession() =
        runTest(testDispatcher) {
            activityController.create().start()
            val result = Session.create(context = activity, coroutineContext = testDispatcher)
            assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
            val session = (result as SessionCreateSuccess).session

            // Destroy the activity before the registration coroutine executes on main thread.
            activityController.destroy()

            // Run the registration coroutine on the main thread.
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()

            // Verify that the session has been destroyed.
            val stubRuntime = session.runtimes.filterIsInstance<StubPerceptionRuntime>().first()
            assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.DESTROYED)

            // Check that configure throws IllegalStateException because the session is destroyed.
            assertFailsWith<IllegalStateException> { session.configure(Config.Builder().build()) }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun create_distinctContextDestroyed_destroysSessionAndRemovesObservers() =
        runTest(testDispatcher) {
            activityController.create().start()
            // Create a custom LifecycleOwner to act as the distinct lifecycleOwner,
            // while the activity is the context.
            val customLifecycleOwner =
                object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry(this)
                }
            customLifecycleOwner.lifecycle.currentState = Lifecycle.State.CREATED

            val result =
                Session.create(
                    context = activity,
                    coroutineContext = testDispatcher,
                    lifecycleOwner = customLifecycleOwner,
                )
            assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
            val session = (result as SessionCreateSuccess).session

            // Let the registration coroutine run.
            ShadowLooper.idleMainLooper()
            advanceUntilIdle()

            // At this point, the session should be active.
            val stubRuntime = session.runtimes.filterIsInstance<StubPerceptionRuntime>().first()
            assertThat(stubRuntime.state).isNotEqualTo(StubPerceptionRuntime.State.DESTROYED)

            // Destroy the context (activity).
            activityController.destroy()
            ShadowLooper.idleMainLooper()

            // The session should now be destroyed.
            assertThat(stubRuntime.state).isEqualTo(StubPerceptionRuntime.State.DESTROYED)

            // And verify that configuring throws IllegalStateException.
            assertFailsWith<IllegalStateException> { session.configure(Config.Builder().build()) }
        }

    private fun createSession(coroutineDispatcher: CoroutineDispatcher = testDispatcher): Session {
        val result = runBlocking {
            Session.create(context = activity, coroutineContext = coroutineDispatcher)
        }
        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        return (result as SessionCreateSuccess).session
    }

    private fun getStubRuntime(): StubPerceptionRuntime {
        return underTest.runtimes.filterIsInstance<StubPerceptionRuntime>().first()
    }

    private fun getStubStateExtender(): StubStateExtender {
        return underTest.stateExtenders.filterIsInstance<StubStateExtender>().first()
    }

    private companion object {
        private const val ARCORE_PACKAGE_NAME = "com.google.ar.core"
    }
}
