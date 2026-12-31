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

package androidx.camera.camera2.adapter

import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import androidx.camera.camera2.impl.CameraInteropStateCallbackRepository
import androidx.camera.camera2.pipe.CameraBackendId
import androidx.camera.camera2.pipe.CameraDevices
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.DoNotDisturbException
import androidx.camera.camera2.pipe.testing.FakeCameraBackend
import androidx.camera.camera2.pipe.testing.FakeCameraDevices
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.common.CameraId
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraUnavailableException
import androidx.camera.core.CameraUnavailableException.CAMERA_UNAVAILABLE_DO_NOT_DISTURB
import androidx.camera.core.CameraXConfig
import androidx.camera.core.InitializationException
import androidx.camera.core.impl.CameraThreadConfig
import androidx.camera.core.impl.CameraUpdateException
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.StreamSpecsCalculator.Companion.NO_OP_STREAM_SPECS_CALCULATOR
import androidx.test.core.app.ApplicationProvider
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.StreamConfigurationMapBuilder
import org.robolectric.util.ReflectionHelpers

@ExperimentalCoroutinesApi
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
@DoNotInstrument
// TOD: b/456085770 - Add @Config(sdk = [Config.ALL_SDKS]) when resolved
class CameraFactoryAdapterTest {
    private val testScope = TestScope()
    private lateinit var threadConfig: CameraThreadConfig
    private val originalFingerprint = Build.FINGERPRINT

    private val metadata0 = createFakeMetadata("0", CameraCharacteristics.LENS_FACING_BACK, true)
    private val metadata1 = createFakeMetadata("1", CameraCharacteristics.LENS_FACING_FRONT, true)
    private val metadata2 = createFakeMetadata("2", CameraCharacteristics.LENS_FACING_BACK, true)
    private val metadata3 = createFakeMetadata("3", CameraCharacteristics.LENS_FACING_BACK, false)

    private lateinit var fakeCameraDevices: FakeDynamicCameraDevices
    private lateinit var fakeCameraPipe: CameraPipe

    @Before
    fun setUp() {
        threadConfig =
            CameraThreadConfig.create(
                CameraXExecutors.mainThreadExecutor(),
                Handler(Looper.getMainLooper()),
            )

        // 1. Create a standard FakeCameraDevices that knows about all possible cameras' metadata.
        val baseFakeDevices =
            FakeCameraDevices(
                defaultCameraBackendId = FakeCameraBackend.FAKE_CAMERA_BACKEND_ID,
                concurrentCameraBackendIds = emptySet(),
                cameraMetadataMap =
                    mapOf(
                        FakeCameraBackend.FAKE_CAMERA_BACKEND_ID to
                            listOf(metadata0, metadata1, metadata2, metadata3)
                    ),
            )

        // 2. Create our delegating fake, overriding the cameraIdsFlow to be controllable.
        fakeCameraDevices = FakeDynamicCameraDevices(baseFakeDevices)

        // 3. A minimal fake CameraPipe that returns our dynamic CameraDevices instance.
        fakeCameraPipe =
            object : CameraPipe by mock() {
                override fun cameras(): CameraDevices = fakeCameraDevices

                override fun createCameraGraph(config: CameraGraph.Config): CameraGraph {
                    return FakeCameraGraph()
                }
            }
    }

    @After
    fun tearDown() {
        // Restore the original fingerprint after each test
        setFingerprint(originalFingerprint)
    }

    @Test
    fun constructor_initializesWithAllCompatibleCameras_whenNoSelector() = testScope.runTest {
        // Arrange
        setFingerprint("fake-fingerprint") // Trigger backward compatibility filter

        // Act
        val factory = createCameraFactoryAdapter(null)

        // Assert
        assertThat(factory.availableCameraIds).containsExactly("0", "1", "2")
    }

    @Test
    fun constructor_initializesWithFilteredCameras_whenSelectorIsUsed() = testScope.runTest {
        // Arrange
        setFingerprint("fake-fingerprint") // Trigger backward compatibility filter

        // Act
        val factory = createCameraFactoryAdapter(CameraSelector.DEFAULT_BACK_CAMERA)

        // Assert
        assertThat(factory.availableCameraIds).containsExactly("0", "2")
    }

    @Test
    fun constructor_notFilterIncompatibleCameras_whenBuildFingerprintIsRobolectric() =
        testScope.runTest {
            // Arrange
            setFingerprint("robolectric") // Should skip backward compatibility filter

            // Act
            val factory = createCameraFactoryAdapter(null)

            // Assert
            assertThat(factory.availableCameraIds).containsExactly("0", "1", "2", "3")
        }

    @Test
    fun onCameraIdsUpdated_refreshesAndFiltersList() = testScope.runTest {
        // Arrange
        setFingerprint("fake-fingerprint")
        val factory = createCameraFactoryAdapter(null)

        // Assert initial state
        assertThat(factory.availableCameraIds).containsExactly("0", "1", "2")

        // Act: Simulate camera "1" being removed from the system
        factory.onCameraIdsUpdated(listOf("0", "2", "3"))

        // Assert: The list should be re-filtered. "3" is incompatible, "1" is gone.
        assertThat(factory.availableCameraIds).containsExactly("0", "2")
    }

    @Test
    fun onCameraIdsUpdated_appliesCameraSelectorToNewList() = testScope.runTest {
        // Arrange
        setFingerprint("fake-fingerprint")
        val factory = createCameraFactoryAdapter(CameraSelector.DEFAULT_BACK_CAMERA)

        // Assert initial state is correct (filters by selector AND compatibility)
        assertThat(factory.availableCameraIds).containsExactly("0", "2")

        // Act: Simulate a new compatible BACK camera ("4") being added, while "1" (FRONT) is
        // removed.
        val metadata4 = createFakeMetadata("4", CameraCharacteristics.LENS_FACING_BACK, true)
        fakeCameraDevices.addMetadata(metadata4) // Make the backend aware of the new camera
        // Simulates a new list to trigger the update.
        factory.onCameraIdsUpdated(
            listOf(metadata0.camera, metadata2.camera, metadata3.camera, metadata4.camera).map {
                it.value
            }
        )

        // Assert: The selector is re-applied. "3" is filtered out for compat.
        assertThat(factory.availableCameraIds).containsExactly("0", "2", "4")
    }

    @Test
    fun getAvailableCameraIds_previewsResult_withoutChangingState() = testScope.runTest {
        // Arrange
        setFingerprint("fake-fingerprint")
        val factory = createCameraFactoryAdapter(null)

        // Assert initial state
        assertThat(factory.availableCameraIds).containsExactly("0", "1", "2")

        // Act: Preview a new list where camera "1" is removed.
        val previewedIds = factory.getAvailableCameraIds(listOf("0", "2", "3"))

        // Assert: The previewed list is correct.
        assertThat(previewedIds).containsExactly("0", "2")
        // Assert: The factory's internal state has NOT changed.
        assertThat(factory.availableCameraIds).containsExactly("0", "1", "2")
    }

    @Test
    fun shutdown_callsShutdownOnDependencies() = testScope.runTest {
        // Arrange
        var isShutdown = false
        val cameraPipe =
            object : CameraPipe by fakeCameraPipe {
                override fun shutdown() {
                    isShutdown = true
                }
            }

        val factory = createCameraFactoryAdapter(null, cameraPipe)

        // Act
        factory.shutdown()

        // Assert
        assertThat(isShutdown).isTrue()
    }

    @Test
    fun shutdown_directExecutor_shutsDownOwnedCameraPipeOnDedicatedThread() {
        val shutdownLatch = CountDownLatch(1)
        val shutdownThread = AtomicReference<Thread?>()
        val shutdownCount = AtomicInteger(0)
        val cameraPipe =
            object : CameraPipe by fakeCameraPipe {
                override fun shutdown() {
                    try {
                        shutdownThread.set(Thread.currentThread())
                        shutdownCount.incrementAndGet()
                    } finally {
                        shutdownLatch.countDown()
                    }
                }
            }
        val factory =
            CameraFactoryAdapter(
                lazyOf(cameraPipe),
                ApplicationProvider.getApplicationContext(),
                threadConfig,
                CameraInteropStateCallbackRepository(),
                null,
                NO_OP_STREAM_SPECS_CALCULATOR,
                CameraXConfig.Builder().build(),
                isDirectExecutor = true,
            )

        factory.shutdown()

        assertThat(shutdownLatch.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(shutdownCount.get()).isEqualTo(1)
        val recordedThread = requireNotNull(shutdownThread.get())
        assertThat(recordedThread).isNotSameInstanceAs(Thread.currentThread())
        assertThat(recordedThread.name).isEqualTo("CXCP-Shutdown")
    }

    @Test
    fun shutdown_nonDirectExecutor_shutsDownOwnedCameraPipeSynchronously() {
        var shutdownThread: Thread? = null
        var shutdownCount = 0
        val cameraPipe =
            object : CameraPipe by fakeCameraPipe {
                override fun shutdown() {
                    shutdownThread = Thread.currentThread()
                    shutdownCount++
                }
            }
        val factory =
            CameraFactoryAdapter(
                lazyOf(cameraPipe),
                ApplicationProvider.getApplicationContext(),
                threadConfig,
                CameraInteropStateCallbackRepository(),
                null,
                NO_OP_STREAM_SPECS_CALCULATOR,
                CameraXConfig.Builder().build(),
                isDirectExecutor = false,
            )

        factory.shutdown()

        assertThat(shutdownCount).isEqualTo(1)
        assertThat(shutdownThread).isSameInstanceAs(Thread.currentThread())
    }

    @Test
    fun shutdown_directExecutor_repeatedShutdown_shutsDownOwnedCameraPipeOnce() {
        val shutdownLatch = CountDownLatch(1)
        val shutdownCount = AtomicInteger(0)
        val cameraPipe =
            object : CameraPipe by fakeCameraPipe {
                override fun shutdown() {
                    try {
                        shutdownCount.incrementAndGet()
                    } finally {
                        shutdownLatch.countDown()
                    }
                }
            }
        val factory =
            CameraFactoryAdapter(
                lazyOf(cameraPipe),
                ApplicationProvider.getApplicationContext(),
                threadConfig,
                CameraInteropStateCallbackRepository(),
                null,
                NO_OP_STREAM_SPECS_CALCULATOR,
                CameraXConfig.Builder().build(),
                isDirectExecutor = true,
            )

        factory.shutdown()
        factory.shutdown()

        assertThat(shutdownLatch.await(5, TimeUnit.SECONDS)).isTrue()
        Thread.getAllStackTraces()
            .keys
            .filter { it.name == "CXCP-Shutdown" }
            .forEach { it.join(TimeUnit.SECONDS.toMillis(5)) }
        assertThat(shutdownCount.get()).isEqualTo(1)
    }

    @Test
    fun shutdown_doesNotShutDownSharedCameraPipe_butClearsCameraXState() {
        var isCameraPipeShutdown = false
        val repository = CameraInteropStateCallbackRepository()
        var closedCount = 0
        val deviceCallback =
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {}

                override fun onClosed(camera: CameraDevice) {
                    closedCount++
                }

                override fun onDisconnected(camera: CameraDevice) {}

                override fun onError(camera: CameraDevice, error: Int) {}
            }
        val sessionConfig =
            SessionConfig.Builder().apply { addDeviceStateCallback(deviceCallback) }.build()
        val closingDevice: CameraDevice =
            mock<CameraDevice>().also { whenever(it.id).thenReturn("0") }
        val stillOpenDevice: CameraDevice =
            mock<CameraDevice>().also { whenever(it.id).thenReturn("1") }
        repository.updateCallbacks(sessionConfig, CameraId("0"))
        repository.updateCallbacks(sessionConfig, CameraId("1"))
        repository.deviceStateCallback.onOpened(closingDevice)
        repository.deviceStateCallback.onOpened(stillOpenDevice)

        val queuedTasks = ArrayDeque<Runnable>()
        val queuedThreadConfig =
            CameraThreadConfig.create(
                { runnable -> queuedTasks.addLast(runnable) },
                Handler(Looper.getMainLooper()),
            )
        val cameraPipe =
            object : CameraPipe by fakeCameraPipe {
                override fun shutdown() {
                    isCameraPipeShutdown = true
                }
            }
        val factory =
            CameraFactoryAdapter(
                lazyOf(cameraPipe),
                ApplicationProvider.getApplicationContext(),
                queuedThreadConfig,
                repository,
                null,
                NO_OP_STREAM_SPECS_CALCULATOR,
                CameraXConfig.Builder().build(),
                isSharedCameraPipe = true,
            )

        // Queue a pending onClosed before shutdown to verify callback drain order.
        queuedThreadConfig.cameraExecutor.execute {
            repository.deviceStateCallback.onClosed(closingDevice)
        }

        factory.shutdown()
        while (queuedTasks.isNotEmpty()) {
            queuedTasks.removeFirst().run()
        }

        assertThat(isCameraPipeShutdown).isFalse()
        assertThat(factory.availableCameraIds).isEmpty()
        assertThrows<CameraUpdateException> { factory.getCamera("0") }
        assertThat(closedCount).isEqualTo(1)
        // After shutdown and executor drain complete, even still-open devices are cleared.
        repository.deviceStateCallback.onClosed(stillOpenDevice)
        assertThat(closedCount).isEqualTo(1)
    }

    @Test
    fun shutdown_deliversCloseDuringCameraPipeShutdownBeforeClearingCallbacks() =
        testScope.runTest {
            val repository = CameraInteropStateCallbackRepository()
            var closedCount = 0
            val deviceCallback =
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {}

                    override fun onClosed(camera: CameraDevice) {
                        closedCount++
                    }

                    override fun onDisconnected(camera: CameraDevice) {}

                    override fun onError(camera: CameraDevice, error: Int) {}
                }
            val sessionConfig =
                SessionConfig.Builder().apply { addDeviceStateCallback(deviceCallback) }.build()
            val mockDevice: CameraDevice =
                mock<CameraDevice>().also { whenever(it.id).thenReturn("0") }
            val stillOpenDevice: CameraDevice =
                mock<CameraDevice>().also { whenever(it.id).thenReturn("1") }
            repository.updateCallbacks(sessionConfig, CameraId("0"))
            repository.updateCallbacks(sessionConfig, CameraId("1"))
            repository.deviceStateCallback.onOpened(mockDevice)
            repository.deviceStateCallback.onOpened(stillOpenDevice)

            val queuedTasks = ArrayDeque<Runnable>()
            val queuedThreadConfig =
                CameraThreadConfig.create(
                    { runnable -> queuedTasks.addLast(runnable) },
                    Handler(Looper.getMainLooper()),
                )
            val cameraPipe =
                object : CameraPipe by fakeCameraPipe {
                    override fun shutdown() {
                        // Simulate CameraDevice.onClosed being queued onto cameraExecutor during
                        // CameraDevice.close() before shutdown() returns.
                        queuedThreadConfig.cameraExecutor.execute {
                            repository.deviceStateCallback.onClosed(mockDevice)
                        }
                    }
                }
            val factory =
                CameraFactoryAdapter(
                    lazyOf(cameraPipe),
                    ApplicationProvider.getApplicationContext(),
                    queuedThreadConfig,
                    repository,
                    null,
                    NO_OP_STREAM_SPECS_CALCULATOR,
                    CameraXConfig.Builder().build(),
                )

            // Ensure lazyCameraPipe is initialized
            assertThat(factory.getCamera("0")).isNotNull()

            factory.shutdown()
            while (queuedTasks.isNotEmpty()) {
                queuedTasks.removeFirst().run()
            }

            assertThat(closedCount).isEqualTo(1)
            // After shutdown and executor drain complete, even still-open devices are cleared
            repository.deviceStateCallback.onClosed(stillOpenDevice)
            assertThat(closedCount).isEqualTo(1)
        }

    @Test
    fun providerNewInstance_mapsCompatibilityFilterDoNotDisturbWithoutShuttingSharedPipe() {
        setFingerprint("fake-fingerprint")
        var sharedPipeShutdownCalled = false
        val dndDevices =
            object : CameraDevices by fakeCameraDevices {
                override fun awaitCameraMetadata(
                    cameraId: CameraId,
                    cameraBackendId: CameraBackendId?,
                ): androidx.camera.camera2.pipe.CameraMetadata? {
                    if (cameraId == CameraId("2")) {
                        throw DoNotDisturbException("DND on compatibility filter camera 2")
                    }
                    return fakeCameraDevices.awaitCameraMetadata(cameraId, cameraBackendId)
                }

                override fun awaitCameraMetadata(cameraId: CameraId) =
                    awaitCameraMetadata(cameraId, null)
            }
        val pipe =
            object : CameraPipe by fakeCameraPipe {
                override fun cameras(): CameraDevices = dndDevices

                override fun shutdown() {
                    sharedPipeShutdownCalled = true
                }
            }

        val thrown =
            assertThrows(InitializationException::class.java) {
                CameraFactoryProvider(sharedCameraPipe = pipe)
                    .newInstance(
                        ApplicationProvider.getApplicationContext(),
                        threadConfig,
                        null,
                        -1L,
                        CameraXConfig.Builder().build(),
                        NO_OP_STREAM_SPECS_CALCULATOR,
                    )
            }
        val cause = thrown.cause as CameraUnavailableException
        assertThat(cause.reason).isEqualTo(CAMERA_UNAVAILABLE_DO_NOT_DISTURB)
        assertThat(cause.cause).isInstanceOf(DoNotDisturbException::class.java)
        assertThat(sharedPipeShutdownCalled).isFalse()
    }

    @Test
    fun providerNewInstance_mapsDoNotDisturbWhenOwnedCameraPipeCreated() {
        setFingerprint("fake-fingerprint")
        val dndSelector =
            CameraSelector.Builder()
                .addCameraFilter { throw DoNotDisturbException("DND during camera selection") }
                .build()

        val thrown =
            assertThrows(InitializationException::class.java) {
                CameraFactoryProvider()
                    .newInstance(
                        ApplicationProvider.getApplicationContext(),
                        threadConfig,
                        dndSelector,
                        -1L,
                        CameraXConfig.Builder().build(),
                        NO_OP_STREAM_SPECS_CALCULATOR,
                    )
            }
        val cause = thrown.cause as CameraUnavailableException
        assertThat(cause.reason).isEqualTo(CAMERA_UNAVAILABLE_DO_NOT_DISTURB)
        assertThat(cause.cause).isInstanceOf(DoNotDisturbException::class.java)
    }

    @Test
    fun providerNewInstance_mapsSelectorMetadataDoNotDisturbWithoutDuplicateQuery() {
        var metadataQueryCount = 0
        val dndDevices =
            object : CameraDevices by fakeCameraDevices {
                override fun awaitCameraMetadata(
                    cameraId: CameraId,
                    cameraBackendId: CameraBackendId?,
                ): androidx.camera.camera2.pipe.CameraMetadata? {
                    if (cameraId == CameraId("0")) {
                        metadataQueryCount++
                        throw DoNotDisturbException("DND on metadata 0")
                    }
                    return fakeCameraDevices.awaitCameraMetadata(cameraId, cameraBackendId)
                }

                override fun awaitCameraMetadata(cameraId: CameraId) =
                    awaitCameraMetadata(cameraId, null)
            }
        val pipe =
            object : CameraPipe by fakeCameraPipe {
                override fun cameras(): CameraDevices = dndDevices
            }

        val thrown =
            assertThrows(InitializationException::class.java) {
                CameraFactoryProvider(sharedCameraPipe = pipe)
                    .newInstance(
                        ApplicationProvider.getApplicationContext(),
                        threadConfig,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        -1L,
                        CameraXConfig.Builder().build(),
                        NO_OP_STREAM_SPECS_CALCULATOR,
                    )
            }
        val cause = thrown.cause as CameraUnavailableException
        assertThat(cause.reason).isEqualTo(CAMERA_UNAVAILABLE_DO_NOT_DISTURB)
        assertThat(cause.cause).isInstanceOf(DoNotDisturbException::class.java)
        assertThat(metadataQueryCount).isEqualTo(1)
    }

    @Test
    fun getCameraAndOnCameraIdsUpdated_mapDoNotDisturbAndPreserveUnrelatedExceptions() {
        var failureToThrow: RuntimeException? = null
        val dndDevices =
            object : CameraDevices by fakeCameraDevices {
                override fun awaitCameraMetadata(
                    cameraId: CameraId,
                    cameraBackendId: CameraBackendId?,
                ): androidx.camera.camera2.pipe.CameraMetadata? {
                    failureToThrow?.let { throw it }
                    return fakeCameraDevices.awaitCameraMetadata(cameraId, cameraBackendId)
                }

                override fun awaitCameraMetadata(cameraId: CameraId) =
                    awaitCameraMetadata(cameraId, null)
            }
        val pipe =
            object : CameraPipe by fakeCameraPipe {
                override fun cameras(): CameraDevices = dndDevices
            }
        setFingerprint("fake-fingerprint")
        val factory = createCameraFactoryAdapter(null, pipe)
        failureToThrow = DoNotDisturbException("DND in getCamera")

        val getCameraError =
            assertThrows(CameraUnavailableException::class.java) { factory.getCamera("0") }
        assertThat(getCameraError.reason).isEqualTo(CAMERA_UNAVAILABLE_DO_NOT_DISTURB)
        assertThat(getCameraError.cause).isInstanceOf(DoNotDisturbException::class.java)

        val updateError =
            assertThrows(InitializationException::class.java) {
                factory.onCameraIdsUpdated(listOf("0", "1", "2"))
            }
        val updateCause = updateError.cause as CameraUnavailableException
        assertThat(updateCause.reason).isEqualTo(CAMERA_UNAVAILABLE_DO_NOT_DISTURB)
        assertThat(updateCause.cause).isInstanceOf(DoNotDisturbException::class.java)
        assertThat(factory.getAvailableCameraIds(listOf("0", "1", "2"))).isEmpty()

        val unrelated = IllegalArgumentException("Unrelated failure")
        failureToThrow = unrelated
        val rawThrown =
            assertThrows(IllegalArgumentException::class.java) { factory.getCamera("0") }
        assertThat(rawThrown).isSameInstanceAs(unrelated)
    }

    private fun setFingerprint(fingerprint: String) {
        ReflectionHelpers.setStaticField(Build::class.java, "FINGERPRINT", fingerprint)
    }

    private fun createFakeMetadata(
        cameraId: String,
        lensFacing: Int,
        hasCompatCap: Boolean,
    ): FakeCameraMetadata {
        val testOutputSize = Size(1280, 720)
        val capabilities =
            if (hasCompatCap) {
                intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
            } else {
                intArrayOf()
            }
        return FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            cameraId = CameraId(cameraId),
            lensFacing = lensFacing,
            characteristicsOverrides =
                mapOf(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to capabilities,
                    CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE to Rect(0, 0, 10, 10),
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                        StreamConfigurationMapBuilder.newBuilder()
                            .addOutputSize(ImageFormat.YUV_444_888, testOutputSize)
                            .addOutputSize(ImageFormat.YUV_420_888, testOutputSize)
                            .addOutputSize(testOutputSize)
                            .addOutputSize(Size(1920, 1080))
                            .addOutputSize(Size(4032, 3024))
                            .addOutputSize(Size(3840, 2160))
                            .addOutputSize(Size(640, 480))
                            .addOutputSize(Size(320, 240))
                            .addOutputSize(/* format= */ 0x21, testOutputSize)
                            .build(),
                ),
        )
    }

    private fun createCameraFactoryAdapter(
        availableCameraSelector: CameraSelector?,
        cameraPipe: CameraPipe = fakeCameraPipe,
        interopCallbacks: CameraInteropStateCallbackRepository =
            CameraInteropStateCallbackRepository(),
    ) =
        CameraFactoryAdapter(
            lazyOf(cameraPipe),
            ApplicationProvider.getApplicationContext(),
            threadConfig,
            interopCallbacks,
            availableCameraSelector,
            NO_OP_STREAM_SPECS_CALCULATOR,
            CameraXConfig.Builder().build(),
        )

    /**
     * A test-only class that delegates to a standard [FakeCameraDevices] but overrides the methods
     * related to camera presence to allow for dynamic updates during a test.
     */
    private class FakeDynamicCameraDevices(private val delegate: FakeCameraDevices) :
        CameraDevices by delegate {
        private var dynamicCameraIdsFlow = MutableStateFlow<List<CameraId>>(emptyList())
        private val dynamicMetadataMap =
            mutableMapOf<CameraId, androidx.camera.camera2.pipe.CameraMetadata>()

        init {
            // Initialize with the delegate's state to be in sync.
            val initialIds = delegate.awaitCameraIds() ?: emptyList()
            for (id in initialIds) {
                val metadata = delegate.awaitCameraMetadata(id)
                if (metadata != null) {
                    dynamicMetadataMap[id] = metadata
                }
            }
            dynamicCameraIdsFlow = MutableStateFlow(initialIds)
        }

        fun addMetadata(metadata: androidx.camera.camera2.pipe.CameraMetadata) {
            dynamicMetadataMap[metadata.camera] = metadata
            dynamicCameraIdsFlow.value = dynamicMetadataMap.map { it.key }
        }

        // --- Override ONLY the methods we need to control ---
        override suspend fun getCameraIds(cameraBackendId: CameraBackendId?): List<CameraId>? =
            dynamicCameraIdsFlow.value

        override suspend fun getCameraMetadata(
            cameraId: CameraId,
            cameraBackendId: CameraBackendId?,
        ): androidx.camera.camera2.pipe.CameraMetadata? = dynamicMetadataMap[cameraId]

        override fun cameraIdsFlow(cameraBackendId: CameraBackendId?): Flow<List<CameraId>> =
            dynamicCameraIdsFlow

        override fun awaitCameraIds(cameraBackendId: CameraBackendId?): List<CameraId>? =
            dynamicCameraIdsFlow.value

        override fun awaitCameraMetadata(
            cameraId: CameraId,
            cameraBackendId: CameraBackendId?,
        ): androidx.camera.camera2.pipe.CameraMetadata? {
            return dynamicMetadataMap[cameraId]
        }

        override fun awaitCameraMetadata(cameraId: CameraId) = awaitCameraMetadata(cameraId, null)
    }
}
