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

package androidx.camera.core

import android.content.Context
import android.os.Looper.getMainLooper
import androidx.arch.core.util.Function
import androidx.camera.core.CameraSelector.LENS_FACING_BACK
import androidx.camera.core.CameraSelector.LENS_FACING_FRONT
import androidx.camera.core.concurrent.CameraCoordinator
import androidx.camera.core.impl.CameraDeviceSurfaceManager
import androidx.camera.core.impl.CameraFactory
import androidx.camera.core.impl.CameraXComponentInitializer
import androidx.camera.core.impl.CameraXComponentInitializers
import androidx.camera.core.impl.QuirkSettings
import androidx.camera.core.impl.QuirkSettingsHolder
import androidx.camera.core.impl.QuirkSettingsLoader
import androidx.camera.core.impl.RecordingCameraXComponentInitializer
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraDeviceSurfaceManager
import androidx.camera.testing.impl.fakes.FakeCameraFactory
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraXTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val quirkSettingsHolder = QuirkSettingsHolder.instance()

    @After
    fun tearDown() {
        quirkSettingsHolder.reset() // Reset after each test
        shadowOf(getMainLooper()).idle() // Ensure any pending updates are processed after reset.
        RecordingCameraXComponentInitializer.reset()
        CameraXComponentInitializers.resetInitializerClassNames()
    }

    @Test
    fun defaultQuirksSettings() {
        val configProvider = createConfigProvider()

        createCameraX(configProvider)

        assertThat(quirkSettingsHolder.get()).isSameInstanceAs(QuirkSettingsHolder.DEFAULT)
    }

    @Test
    fun updateQuirkSettings_byCameraXConfig() {
        // Arrange: disable all quirks by CameraXConfig
        val quirkSettings = QuirkSettings.withAllQuirksDisabled()
        val configProvider = createConfigProvider(quirkSettings = quirkSettings)

        // Act.
        createCameraX(configProvider)

        // Assert.
        assertThat(quirkSettingsHolder.get()).isSameInstanceAs(quirkSettings)
    }

    @Test
    fun updateQuirkSettings_multipleTimes_byCameraXConfig() {
        // Arrange: disable all quirks by CameraXConfig
        val quirkSettings = QuirkSettings.withAllQuirksDisabled()
        val configProvider = createConfigProvider(quirkSettings = quirkSettings)

        // Act.
        createCameraX(configProvider)

        // Assert.
        assertThat(quirkSettingsHolder.get()).isSameInstanceAs(quirkSettings)

        // Arrange: enable default quirks by CameraXConfig
        val quirkSettings2 = QuirkSettings.withDefaultBehavior()
        val configProvider2 = createConfigProvider(quirkSettings = quirkSettings2)

        // Act.
        createCameraX(configProvider2)

        // Assert.
        assertThat(quirkSettingsHolder.get()).isSameInstanceAs(quirkSettings2)
    }

    @Test
    fun updateQuirkSettings_byQuirkSettingsLoader() {
        val configProvider = CameraXConfig.Provider { CameraXConfig.Builder().build() }
        // Arrange: disable all quirks by quirkSettingsLoader
        val quirkSettingsLoader =
            Function<Context, QuirkSettings> { QuirkSettings.withAllQuirksDisabled() }

        // Act.
        createCameraX(configProvider, quirkSettingsLoader)

        // Assert.
        val settings = quirkSettingsHolder.get()
        assertThat(settings.isEnabledWhenDeviceHasQuirk).isEqualTo(false)
        assertThat(settings.forceEnabledQuirks).isEmpty()
        assertThat(settings.forceDisabledQuirks).isEmpty()
    }

    @Test
    fun disableQuirks_cameraXConfigHasHigherPriorityThanQuirkSettingsLoader() {
        // Arrange: enable default quirks by CameraXConfig
        val quirkSettings = QuirkSettings.withDefaultBehavior()
        val configProvider = createConfigProvider(quirkSettings = quirkSettings)
        // Arrange: disable quirks by quirkSettingsLoader
        val quirkSettingsLoader =
            Function<Context, QuirkSettings> { QuirkSettings.withAllQuirksDisabled() }

        // Act.
        createCameraX(configProvider, quirkSettingsLoader)

        // Assert: CameraXConfig has higher priority.
        val settings = quirkSettingsHolder.get()
        assertThat(settings).isSameInstanceAs(quirkSettings)
    }

    @Test
    fun init_createAndSetCameraUseCaseAdapterProviderToCameraInfo() {
        // Arrange.
        val cameraInfo1 = FakeCameraInfoInternal("0", 0, LENS_FACING_BACK)
        val cameraInfo2 = FakeCameraInfoInternal("1", 0, LENS_FACING_FRONT)
        val cameras = listOf(FakeCamera(cameraInfo1), FakeCamera(cameraInfo2))
        val cameraFactoryProvider = createCameraFactoryProvider(cameras)
        val configProvider = createConfigProvider(cameraFactoryProvider = cameraFactoryProvider)

        // Act.
        val cameraX = createCameraX(configProvider)
        cameraX.initializeFuture.get(300L, TimeUnit.MILLISECONDS)

        // Assert.
        assertThat(cameraX.cameraUseCaseAdapterProvider).isNotNull()
        assertThat(cameraInfo1.cameraUseCaseAdapterProvider).isNotNull()
        assertThat(cameraInfo2.cameraUseCaseAdapterProvider).isNotNull()
    }

    @Test
    fun rotationProviderIsShutdown() {
        val cameraX = createCameraX(createConfigProvider())
        cameraX.initializeFuture.get()
        val rotationProvider = cameraX.rotationProvider
        assertThat(rotationProvider.isShutdown).isFalse()
        cameraX.shutdown().get()
        assertThat(rotationProvider.isShutdown).isTrue()
    }

    @Test
    fun init_success_notifiesRegisteredComponentInitializers() {
        // Arrange.
        registerComponentInitializer(RecordingCameraXComponentInitializer::class.java.name)
        val cameraInfo1 = FakeCameraInfoInternal("0", 0, LENS_FACING_BACK)
        val cameraInfo2 = FakeCameraInfoInternal("1", 0, LENS_FACING_FRONT)
        val cameras = listOf(FakeCamera(cameraInfo1), FakeCamera(cameraInfo2))
        val configProvider =
            createConfigProvider(cameraFactoryProvider = createCameraFactoryProvider(cameras))

        // Act: direct executors make initialization and notification synchronous.
        val cameraX = createCameraX(configProvider)
        cameraX.initializeFuture.get(300L, TimeUnit.MILLISECONDS)

        // Assert.
        val receivedInfos = RecordingCameraXComponentInitializer.receivedInfos
        assertThat(receivedInfos).hasSize(1)
        assertThat(receivedInfos[0].appContext).isSameInstanceAs(context.applicationContext)
        assertThat(receivedInfos[0].cameraInfos).containsExactly(cameraInfo1, cameraInfo2)
        // The background executor is owned by the instance and stops when it shuts down.
        assertThat(receivedInfos[0].backgroundExecutor)
            .isInstanceOf(ComponentInitializerExecutor::class.java)
        cameraX.shutdown().get()
    }

    @Test
    fun noConfiguredCameraExecutor_backgroundExecutorThreadEndsOnShutdown() {
        // Arrange: no camera executor is configured, so CameraX uses its own executors.
        registerComponentInitializer(RecordingCameraXComponentInitializer::class.java.name)
        val cameras = listOf(FakeCamera(FakeCameraInfoInternal("0", 0, LENS_FACING_BACK)))
        val configProvider = CameraXConfig.Provider {
            CameraXConfig.Builder()
                .setCameraFactoryProvider(createCameraFactoryProvider(cameras))
                .setDeviceSurfaceManagerProvider { _, _, _, _ -> FakeCameraDeviceSurfaceManager() }
                .setUseCaseConfigFactoryProvider { _, _ -> FakeUseCaseConfigFactory() }
                .build()
        }
        val cameraX = createCameraX(configProvider)
        cameraX.initializeFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        val info = awaitReceivedInfo()

        // Act: run a task on the background executor, then shut down CameraX.
        val threadRef = AtomicReference<Thread>()
        val taskDone = CountDownLatch(1)
        info.backgroundExecutor.execute {
            threadRef.set(Thread.currentThread())
            taskDone.countDown()
        }
        assertThat(taskDone.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
        cameraX.shutdown().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)

        // Assert: the task ran on the CameraX-owned thread, which ends with the shutdown. The
        // thread may still be exiting when the shutdown future completes, so wait for it.
        assertThat(threadRef.get().name).isEqualTo("CameraX-component_init")
        threadRef.get().join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS))
        assertThat(threadRef.get().isAlive).isFalse()
        assertThrows(RejectedExecutionException::class.java) { info.backgroundExecutor.execute {} }
    }

    @Test
    fun init_failure_doesNotNotifyComponentInitializers() {
        // Arrange: a config without a CameraFactory fails to initialize without retrying.
        registerComponentInitializer(RecordingCameraXComponentInitializer::class.java.name)
        val configProvider = CameraXConfig.Provider {
            CameraXConfig.Builder()
                .setCameraExecutor(CameraXExecutors.directExecutor())
                .setCameraProviderInitRetryPolicy(RetryPolicy.NEVER)
                .build()
        }

        // Act: direct executors make initialization and notification synchronous.
        val cameraX = createCameraX(configProvider)
        val result = runCatching { cameraX.initializeFuture.get(300L, TimeUnit.MILLISECONDS) }

        // Assert.
        assertThat(result.exceptionOrNull()).isInstanceOf(ExecutionException::class.java)
        assertThat(RecordingCameraXComponentInitializer.receivedInfos).isEmpty()
    }

    /**
     * Creates a [CameraX]. With the direct camera executor of [createConfigProvider],
     * initialization and the component initializer notification run synchronously, so nothing runs
     * after the test returns that could leak into another test that registers an initializer.
     */
    private fun createCameraX(
        configProvider: CameraXConfig.Provider,
        quirkSettingsLoader: Function<Context, QuirkSettings> = QuirkSettingsLoader(),
    ) = CameraX(context, configProvider, quirkSettingsLoader)

    /** Waits for the component initializer notification, which may run on another thread. */
    private fun awaitReceivedInfo(): CameraXComponentInitializer.InitializationInfo {
        val deadline = TimeSource.Monotonic.markNow() + TIMEOUT_SECONDS.seconds
        while (RecordingCameraXComponentInitializer.receivedInfos.isEmpty()) {
            check(!deadline.hasPassedNow()) { "The initializer wasn't notified." }
            Thread.yield()
        }
        return RecordingCameraXComponentInitializer.receivedInfos.single()
    }

    private fun registerComponentInitializer(className: String) {
        CameraXComponentInitializers.initializerClassNames = listOf(className)
    }

    private fun createCameraFactoryProvider(
        cameras: List<FakeCamera>,
        cameraCoordinator: CameraCoordinator = FakeCameraCoordinator(),
    ) = CameraFactory.Provider { _, _, _, _, _, _ ->
        FakeCameraFactory().apply {
            for (camera in cameras) {
                val cameraInfo = camera.cameraInfoInternal
                insertCamera(cameraInfo.lensFacing, cameraInfo.cameraId) { camera }
            }
            this.cameraCoordinator = cameraCoordinator
        }
    }

    private fun createConfigProvider(
        cameraFactoryProvider: CameraFactory.Provider = CameraFactory.Provider { _, _, _, _, _, _ ->
            FakeCameraFactory()
        },
        cameraDeviceSurfaceManager: CameraDeviceSurfaceManager.Provider =
            CameraDeviceSurfaceManager.Provider { _, _, _, _ ->
                FakeCameraDeviceSurfaceManager()
            },
        useCaseConfigFactoryProvider: UseCaseConfigFactory.Provider =
            UseCaseConfigFactory.Provider { _, _ ->
                FakeUseCaseConfigFactory()
            },
        cameraExecutor: Executor = CameraXExecutors.directExecutor(),
        quirkSettings: QuirkSettings? = null,
    ) = CameraXConfig.Provider {
        CameraXConfig.Builder()
            .apply {
                setCameraFactoryProvider(cameraFactoryProvider)
                setDeviceSurfaceManagerProvider(cameraDeviceSurfaceManager)
                setUseCaseConfigFactoryProvider(useCaseConfigFactoryProvider)
                setCameraExecutor(cameraExecutor)
                quirkSettings?.let { setQuirkSettings(it) }
            }
            .build()
    }

    private companion object {
        private const val TIMEOUT_SECONDS = 5L
    }
}
