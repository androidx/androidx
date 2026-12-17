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

package androidx.camera.extensions

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.util.Range
import android.util.Size
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraProvider
import androidx.camera.core.CameraSelector
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.ForwardingCameraInfo
import androidx.camera.core.impl.QuirkSettings
import androidx.camera.core.impl.QuirkSettingsHolder
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities.CaptureConfig
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = 33)
class ExtensionsManagerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var extensionsManager: ExtensionsManager

    @After
    fun tearDown() {
        ShadowBuild.reset()
        reloadDeviceQuirks()
        val shutdownFuture =
            if (::extensionsManager.isInitialized) {
                extensionsManager.shutdown()
            } else {
                ExtensionsManager(
                        ExtensionsManager.ExtensionsAvailability.NONE,
                        createFakeCameraProvider(),
                    )
                    .shutdown()
            }
        shutdownFuture[10000, TimeUnit.MILLISECONDS]
        joinAndAssertNoFallbackInitThreadsAlive()
    }

    private fun joinAndAssertNoFallbackInitThreadsAlive() {
        for (thread in Thread.getAllStackTraces().keys) {
            if (thread.name.startsWith("CameraX-extensions_init") && thread.isAlive) {
                thread.join(5000)
                assertThat(thread.isAlive).isFalse()
            }
        }
    }

    @Test
    fun getEstimatedCaptureLatencyRangeMillis_returnsValueFromCapabilities() = runBlocking {
        val extensionMode = ExtensionMode.BOKEH
        val latencyRange = Range(100L, 500L)
        val captureSize = Size(1920, 1080)

        val capabilities =
            FakeCameraExtensionCapabilities(
                estimatedCaptureLatencyRangeMillis =
                    mapOf(CaptureConfig(captureSize, ImageFormat.JPEG) to latencyRange),
                outputSizesFormat = mapOf(ImageFormat.JPEG to setOf(captureSize)),
            )

        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                setCameraExtensionCapabilities(CameraExtensionMode.BOKEH, capabilities)
            }

        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseCameraSelector =
            CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

        assertThat(
                extensionsManager.getEstimatedCaptureLatencyRange(baseCameraSelector, extensionMode)
            )
            .isEqualTo(latencyRange)
    }

    @Test
    fun getEstimatedCaptureLatencyRangeMillis_selectsLargestJpegSizeFromCapabilities() =
        runBlocking {
            val extensionMode = ExtensionMode.BOKEH
            val latencyRange = Range(100L, 500L)
            val smallSize = Size(640, 480)
            val largeSize = Size(1920, 1080)

            val capabilities =
                FakeCameraExtensionCapabilities(
                    estimatedCaptureLatencyRangeMillis =
                        mapOf(CaptureConfig(largeSize, ImageFormat.JPEG) to latencyRange),
                    outputSizesFormat = mapOf(ImageFormat.JPEG to setOf(largeSize, smallSize)),
                )

            val cameraInfo =
                FakeCameraInfoInternal("0").apply {
                    setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                    setCameraExtensionCapabilities(CameraExtensionMode.BOKEH, capabilities)
                }

            extensionsManager =
                ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
            val baseCameraSelector =
                CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

            assertThat(
                    extensionsManager.getEstimatedCaptureLatencyRange(
                        baseCameraSelector,
                        extensionMode,
                    )
                )
                .isEqualTo(latencyRange)
        }

    @Test
    fun getEstimatedCaptureLatencyRange_emptyJpegSizes_fallsBackToResolutionZero() = runBlocking {
        val extensionMode = ExtensionMode.BOKEH
        val latencyRange = Range(50L, 200L)
        val capabilities =
            FakeCameraExtensionCapabilities(
                estimatedCaptureLatencyRangeMillis =
                    mapOf(
                        CaptureConfig(SizeUtil.RESOLUTION_ZERO, ImageFormat.JPEG) to latencyRange
                    ),
                outputSizesFormat = emptyMap(),
            )
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                setCameraExtensionCapabilities(CameraExtensionMode.BOKEH, capabilities)
            }

        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseCameraSelector =
            CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

        assertThat(
                extensionsManager.getEstimatedCaptureLatencyRange(baseCameraSelector, extensionMode)
            )
            .isEqualTo(latencyRange)
    }

    @Test
    fun getEstimatedCaptureLatencyRange_noneMode_returnsNull() = runBlocking {
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                setCameraExtensionCapabilities(
                    CameraExtensionMode.BOKEH,
                    FakeCameraExtensionCapabilities(),
                )
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseCameraSelector =
            CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

        assertThat(
                extensionsManager.getEstimatedCaptureLatencyRange(
                    baseCameraSelector,
                    ExtensionMode.NONE,
                )
            )
            .isNull()
    }

    @Suppress("DEPRECATION")
    @Test
    fun getExtensionEnabledCameraSelector_noneReturnsOriginalSelector() = runBlocking {
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseSelector = CameraSelector.DEFAULT_BACK_CAMERA

        assertThat(
                extensionsManager.getExtensionEnabledCameraSelector(
                    baseSelector,
                    ExtensionMode.NONE,
                )
            )
            .isSameInstanceAs(baseSelector)
    }

    @Suppress("DEPRECATION")
    @Test
    fun getExtensionEnabledCameraSelector_throwsWhenAlreadyAppliedOrUnsupported(): Unit =
        runBlocking {
            val cameraInfo =
                FakeCameraInfoInternal("0").apply {
                    setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                }
            extensionsManager =
                ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
            val bokehSelector =
                extensionsManager.getExtensionEnabledCameraSelector(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )

            assertThat(bokehSelector.cameraFilterSet)
                .contains(ExtensionCameraFilter(ExtensionMode.BOKEH))

            assertThrows(IllegalArgumentException::class.java) {
                extensionsManager.getExtensionEnabledCameraSelector(
                    bokehSelector,
                    ExtensionMode.BOKEH,
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                extensionsManager.getExtensionEnabledCameraSelector(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.HDR,
                )
            }
        }

    @Test
    fun isImageAnalysisSupported_returnsTrueForNoneAndFalseForEnabledModes() = runBlocking {
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))

        assertThat(
                extensionsManager.isImageAnalysisSupported(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.NONE,
                )
            )
            .isTrue()
        assertThat(
                extensionsManager.isImageAnalysisSupported(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
    }

    @Test
    fun extensionModeConstants_matchCameraExtensionMode() {
        assertThat(ExtensionMode.NONE).isEqualTo(CameraExtensionMode.NONE)
        assertThat(ExtensionMode.BOKEH).isEqualTo(CameraExtensionMode.BOKEH)
        assertThat(ExtensionMode.HDR).isEqualTo(CameraExtensionMode.HDR)
        assertThat(ExtensionMode.NIGHT).isEqualTo(CameraExtensionMode.NIGHT)
        assertThat(ExtensionMode.FACE_RETOUCH).isEqualTo(CameraExtensionMode.FACE_RETOUCH)
        assertThat(ExtensionMode.AUTO).isEqualTo(CameraExtensionMode.AUTO)
    }

    @Test
    fun isExtensionAvailable_returnsFalseWhenDisabledByQuirk() = runBlocking {
        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setModel("SM-A528B")
        reloadDeviceQuirks()
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH, CameraExtensionMode.AUTO))
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))

        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.AUTO,
                )
            )
            .isTrue()
    }

    @Test
    fun getInstanceAsync_doesNotBlockCallerThread() {
        val startedLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)
        val queryThread = AtomicReference<Thread>()
        val callerThread = Thread.currentThread()
        val cameraInfo =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
            ) { extensions ->
                queryThread.set(Thread.currentThread())
                startedLatch.countDown()
                check(releaseLatch.await(5, TimeUnit.SECONDS))
                extensions
            }

        try {
            val future =
                ExtensionsManager.getInstanceAsync(context, createFakeCameraProvider(cameraInfo))
            assertThat(future.isDone).isFalse()
            assertThat(startedLatch.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(queryThread.get()).isNotSameInstanceAs(callerThread)
            assertThat(future.isDone).isFalse()

            releaseLatch.countDown()
            extensionsManager = future[5, TimeUnit.SECONDS]
            assertThat(
                    extensionsManager.isExtensionAvailable(
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        ExtensionMode.BOKEH,
                    )
                )
                .isTrue()
        } finally {
            releaseLatch.countDown()
        }
    }

    @Test
    fun getInstanceAsync_preWarmsAllAvailableCameras() = runBlocking {
        val backQueries = AtomicInteger(0)
        val frontQueries = AtomicInteger(0)
        val backModeQueries = mutableSetOf<Int>()
        val frontModeQueries = mutableSetOf<Int>()
        val backCamera =
            createCameraInfo(
                cameraId = "0",
                lensFacing = CameraSelector.LENS_FACING_BACK,
                supportedExtensions = setOf(CameraExtensionMode.BOKEH, 100),
                onQuerySupportedExtensions = { extensions ->
                    backQueries.incrementAndGet()
                    extensions
                },
                onIsExtensionSupported = { mode, extensions ->
                    backModeQueries.add(mode)
                    extensions.contains(mode)
                },
            )
        val frontCamera =
            createCameraInfo(
                cameraId = "1",
                lensFacing = CameraSelector.LENS_FACING_FRONT,
                supportedExtensions = setOf(CameraExtensionMode.NIGHT),
                onQuerySupportedExtensions = { extensions ->
                    frontQueries.incrementAndGet()
                    extensions
                },
                onIsExtensionSupported = { mode, extensions ->
                    frontModeQueries.add(mode)
                    extensions.contains(mode)
                },
            )

        extensionsManager =
            ExtensionsManager.getInstance(
                context,
                createFakeCameraProvider(backCamera, frontCamera),
            )

        assertThat(backQueries.get()).isEqualTo(1)
        assertThat(frontQueries.get()).isEqualTo(1)
        val standardModes =
            setOf(
                ExtensionMode.BOKEH,
                ExtensionMode.HDR,
                ExtensionMode.NIGHT,
                ExtensionMode.FACE_RETOUCH,
                ExtensionMode.AUTO,
            )
        assertThat(backModeQueries).containsAtLeastElementsIn(standardModes + 100)
        assertThat(frontModeQueries).containsAtLeastElementsIn(standardModes)
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    ExtensionMode.NIGHT,
                )
            )
            .isTrue()
    }

    @Test
    fun getInstanceAsync_cancellingCallerFutureDoesNotCancelSharedInit() {
        val startedLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)
        val cameraInfo =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
            ) { extensions ->
                startedLatch.countDown()
                releaseLatch.await(5, TimeUnit.SECONDS)
                extensions
            }
        val provider = createFakeCameraProvider(cameraInfo)

        try {
            val future1 = ExtensionsManager.getInstanceAsync(context, provider)
            val future2 = ExtensionsManager.getInstanceAsync(context, provider)
            assertThat(startedLatch.await(5, TimeUnit.SECONDS)).isTrue()

            future1.cancel(true)
            assertThat(future1.isCancelled).isTrue()
            assertThat(future2.isCancelled).isFalse()

            releaseLatch.countDown()
            extensionsManager = future2[5, TimeUnit.SECONDS]
            assertThat(
                    extensionsManager.isExtensionAvailable(
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        ExtensionMode.BOKEH,
                    )
                )
                .isTrue()
            assertThat(ExtensionsManager.getInstanceAsync(context, provider)[5, TimeUnit.SECONDS])
                .isSameInstanceAs(extensionsManager)
        } finally {
            releaseLatch.countDown()
        }
    }

    @Test
    fun shutdown_whileInitInFlight_doesNotDeadlockAndResetsState() {
        val startedLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)
        val queryCount = AtomicInteger(0)
        val cameraInfo =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
            ) { extensions ->
                if (queryCount.incrementAndGet() == 1) {
                    startedLatch.countDown()
                    releaseLatch.await(5, TimeUnit.SECONDS)
                }
                extensions
            }
        val provider = createFakeCameraProvider(cameraInfo)

        try {
            val initFuture = ExtensionsManager.getInstanceAsync(context, provider)
            assertThat(startedLatch.await(5, TimeUnit.SECONDS)).isTrue()

            val shutdownFuture =
                ExtensionsManager(ExtensionsManager.ExtensionsAvailability.NONE, provider)
                    .shutdown()
            assertThat(shutdownFuture.isDone).isFalse()

            assertThrows(IllegalStateException::class.java) {
                ExtensionsManager.getInstanceAsync(context, provider)
            }

            releaseLatch.countDown()
            shutdownFuture[5, TimeUnit.SECONDS]
            val firstManager = initFuture[5, TimeUnit.SECONDS]
            assertThat(firstManager).isNotNull()

            extensionsManager =
                ExtensionsManager.getInstanceAsync(context, provider)[5, TimeUnit.SECONDS]
            assertThat(extensionsManager).isNotSameInstanceAs(firstManager)
            assertThat(queryCount.get()).isEqualTo(2)
            assertThat(
                    extensionsManager.isExtensionAvailable(
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        ExtensionMode.BOKEH,
                    )
                )
                .isTrue()
        } finally {
            releaseLatch.countDown()
        }
    }

    @Test
    fun shutdown_cancellingCallerFutureDoesNotCancelSharedDeinit() {
        val startedLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)
        val cameraInfo =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
            ) { extensions ->
                startedLatch.countDown()
                releaseLatch.await(5, TimeUnit.SECONDS)
                extensions
            }
        val provider = createFakeCameraProvider(cameraInfo)

        try {
            val initFuture = ExtensionsManager.getInstanceAsync(context, provider)
            assertThat(startedLatch.await(5, TimeUnit.SECONDS)).isTrue()

            val managerStub =
                ExtensionsManager(ExtensionsManager.ExtensionsAvailability.NONE, provider)
            val shutdownFuture1 = managerStub.shutdown()
            val shutdownFuture2 = managerStub.shutdown()

            shutdownFuture1.cancel(true)
            assertThat(shutdownFuture1.isCancelled).isTrue()
            assertThat(shutdownFuture2.isCancelled).isFalse()

            releaseLatch.countDown()
            shutdownFuture2[5, TimeUnit.SECONDS]
            assertThat(initFuture[5, TimeUnit.SECONDS]).isNotNull()
        } finally {
            releaseLatch.countDown()
        }
    }

    @Test
    fun getInstanceAsync_runtimeExceptionOnAllCameras_degradesToNone() = runBlocking {
        val failingCamera =
            createCameraInfo(cameraId = "0") {
                throw IllegalStateException("Simulated proxy failure")
            }

        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(failingCamera))

        assertThat(extensionsManager.extensionsAvailability)
            .isEqualTo(ExtensionsManager.ExtensionsAvailability.NONE)
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
    }

    @Test
    fun getInstanceAsync_runtimeExceptionOnOneCamera_preservesOtherCameras() = runBlocking {
        val failingBackQueries = AtomicInteger(0)
        val backModeQueries = AtomicInteger(0)
        val failingBackCamera =
            createCameraInfo(
                cameraId = "0",
                lensFacing = CameraSelector.LENS_FACING_BACK,
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                onIsExtensionSupported = { _, _ ->
                    backModeQueries.incrementAndGet()
                    true
                },
            ) {
                failingBackQueries.incrementAndGet()
                throw IllegalStateException("Simulated proxy failure")
            }
        val workingFrontCamera =
            FakeCameraInfoInternal("1", CameraSelector.LENS_FACING_FRONT).apply {
                setSupportedExtensions(setOf(CameraExtensionMode.NIGHT))
            }

        extensionsManager =
            ExtensionsManager.getInstance(
                context,
                createFakeCameraProvider(failingBackCamera, workingFrontCamera),
            )

        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    ExtensionMode.NIGHT,
                )
            )
            .isTrue()
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
        assertThat(failingBackQueries.get()).isEqualTo(1)
        assertThat(backModeQueries.get()).isEqualTo(0)
    }

    @Test
    fun getInstanceAsync_assertionErrorOnCamera_degradesToNone() = runBlocking {
        val failingCamera =
            createCameraInfo(cameraId = "0") { throw AssertionError("Simulated IPC assertion") }

        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(failingCamera))

        assertThat(extensionsManager.extensionsAvailability)
            .isEqualTo(ExtensionsManager.ExtensionsAvailability.NONE)
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
    }

    @Test
    fun getInstanceAsync_cameraAccessExceptionOnOneCamera_preservesOtherCameras() = runBlocking {
        val failingBackQueries = AtomicInteger(0)
        val backModeQueries = AtomicInteger(0)
        val failingBackCamera =
            createCameraInfo(
                cameraId = "0",
                lensFacing = CameraSelector.LENS_FACING_BACK,
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                onIsExtensionSupported = { _, _ ->
                    backModeQueries.incrementAndGet()
                    true
                },
            ) {
                failingBackQueries.incrementAndGet()
                throw CameraAccessException(CameraAccessException.CAMERA_ERROR)
            }
        val workingFrontCamera =
            FakeCameraInfoInternal("1", CameraSelector.LENS_FACING_FRONT).apply {
                setSupportedExtensions(setOf(CameraExtensionMode.NIGHT))
            }

        extensionsManager =
            ExtensionsManager.getInstance(
                context,
                createFakeCameraProvider(failingBackCamera, workingFrontCamera),
            )

        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    ExtensionMode.NIGHT,
                )
            )
            .isTrue()
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
        assertThat(failingBackQueries.get()).isEqualTo(1)
        assertThat(backModeQueries.get()).isEqualTo(0)
    }

    @Test
    fun getInstanceAsync_isExtensionSupportedFailure_cachesUnavailableModeAndPreservesOtherModes() =
        runBlocking {
            val nightQueries = AtomicInteger(0)
            val cameraInfo =
                createCameraInfo(
                    cameraId = "0",
                    supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                    onIsExtensionSupported = { mode, extensions ->
                        if (mode == ExtensionMode.NIGHT) {
                            nightQueries.incrementAndGet()
                            throw CameraAccessException(CameraAccessException.CAMERA_ERROR)
                        }
                        extensions.contains(mode)
                    },
                )

            extensionsManager =
                ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))

            assertThat(
                    extensionsManager.isExtensionAvailable(
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        ExtensionMode.BOKEH,
                    )
                )
                .isTrue()
            assertThat(
                    extensionsManager.isExtensionAvailable(
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        ExtensionMode.NIGHT,
                    )
                )
                .isFalse()
            assertThat(nightQueries.get()).isEqualTo(1)
        }

    @Test
    fun getInstanceAsync_nonAssertionError_resetsStateAndPropagates() {
        val expectedError = Error("Simulated fatal error")
        val failingCamera = createCameraInfo(cameraId = "0") { throw expectedError }

        val exception =
            assertThrows(ExecutionException::class.java) {
                ExtensionsManager.getInstanceAsync(
                        context,
                        createFakeCameraProvider(failingCamera),
                    )[5, TimeUnit.SECONDS]
            }
        assertThat(exception.cause).isSameInstanceAs(expectedError)

        val validCamera =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
            }
        extensionsManager =
            ExtensionsManager.getInstanceAsync(context, createFakeCameraProvider(validCamera))[
                    5, TimeUnit.SECONDS]
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isTrue()
    }

    @Test
    fun getInstanceAsync_fatalFailure_resetsStateAndAllowsRetry() {
        val invalidProvider = createFakeCameraProvider(mock(CameraInfo::class.java))
        val failedFuture = ExtensionsManager.getInstanceAsync(context, invalidProvider)

        val exception =
            assertThrows(ExecutionException::class.java) { failedFuture[5, TimeUnit.SECONDS] }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)

        val validCamera =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
            }
        extensionsManager =
            ExtensionsManager.getInstanceAsync(context, createFakeCameraProvider(validCamera))[
                    5, TimeUnit.SECONDS]
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isTrue()
    }

    @Test
    fun getInstanceAsync_withConfiguredCameraExecutor_runsOnConfiguredExecutor() {
        val customExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "custom-camera-executor").apply { isDaemon = true }
        }
        try {
            val workerThreadName = AtomicReference<String>()
            val cameraInfo =
                createCameraInfo(
                    cameraId = "0",
                    supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                    onQuerySupportedExtensions = { extensions ->
                        workerThreadName.set(Thread.currentThread().name)
                        extensions
                    },
                )

            extensionsManager =
                ExtensionsManager.getInstanceAsync(
                        context,
                        createFakeCameraProvider(
                            cameraInfo,
                            configuredCameraExecutor = customExecutor,
                        ),
                    )[5, TimeUnit.SECONDS]

            joinAndAssertNoFallbackInitThreadsAlive()
            assertThat(workerThreadName.get()).isEqualTo("custom-camera-executor")
            assertThat(
                    Thread.getAllStackTraces().keys.filter {
                        it.name.startsWith("CameraX-extensions_init") && it.isAlive
                    }
                )
                .isEmpty()
            assertThat(
                    extensionsManager.isExtensionAvailable(
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        ExtensionMode.BOKEH,
                    )
                )
                .isTrue()
        } finally {
            customExecutor.shutdownNow()
            assertThat(customExecutor.awaitTermination(5, TimeUnit.SECONDS)).isTrue()
        }
    }

    @Test
    fun getInstanceAsync_withDirectConfiguredExecutor_propagatesFailureAndAllowsRetry() {
        val queryThread = AtomicReference<Thread>()
        val expectedError = Error("Simulated synchronous failure")
        val failingCamera =
            createCameraInfo(cameraId = "0") {
                queryThread.set(Thread.currentThread())
                throw expectedError
            }

        val callerThread = Thread.currentThread()
        val exception =
            assertThrows(ExecutionException::class.java) {
                ExtensionsManager.getInstanceAsync(
                        context,
                        createFakeCameraProvider(
                            failingCamera,
                            configuredCameraExecutor = CameraXExecutors.directExecutor(),
                        ),
                    )[5, TimeUnit.SECONDS]
            }
        assertThat(queryThread.get()).isSameInstanceAs(callerThread)
        assertThat(exception.cause).isSameInstanceAs(expectedError)

        val retryThread = AtomicReference<Thread>()
        val validCamera =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                onQuerySupportedExtensions = { extensions ->
                    retryThread.set(Thread.currentThread())
                    extensions
                },
            )
        extensionsManager =
            ExtensionsManager.getInstanceAsync(
                    context,
                    createFakeCameraProvider(
                        validCamera,
                        configuredCameraExecutor = CameraXExecutors.directExecutor(),
                    ),
                )[5, TimeUnit.SECONDS]
        assertThat(retryThread.get()).isSameInstanceAs(callerThread)
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isTrue()
    }

    @Test
    fun getInstanceAsync_whenDispatchThrowsNonRejectedException_resetsStateAndAllowsRetry() {
        val failingExecutor = Executor { throw IllegalStateException("Dispatch failure") }
        val throwingCamera = createCameraInfo(cameraId = "0")

        val exception =
            assertThrows(ExecutionException::class.java) {
                ExtensionsManager.getInstanceAsync(
                        context,
                        createFakeCameraProvider(
                            throwingCamera,
                            configuredCameraExecutor = failingExecutor,
                        ),
                    )[5, TimeUnit.SECONDS]
            }
        joinAndAssertNoFallbackInitThreadsAlive()
        assertThat(exception.cause).isInstanceOf(IllegalStateException::class.java)
        assertThat(
                Thread.getAllStackTraces().keys.filter {
                    it.name.startsWith("CameraX-extensions_init") && it.isAlive
                }
            )
            .isEmpty()

        val validCamera =
            createCameraInfo(cameraId = "0", supportedExtensions = setOf(CameraExtensionMode.BOKEH))
        extensionsManager =
            ExtensionsManager.getInstanceAsync(
                    context,
                    createFakeCameraProvider(
                        validCamera,
                        configuredCameraExecutor = CameraXExecutors.directExecutor(),
                    ),
                )[5, TimeUnit.SECONDS]
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isTrue()
    }

    @Test
    fun getInstanceAsync_whenConfiguredExecutorRejects_fallsBackToInternalExecutor() {
        val rejectingExecutor = Executor { throw RejectedExecutionException("Executor shut down") }
        val workerThreadRef = AtomicReference<Thread>()
        val cameraInfo =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                onQuerySupportedExtensions = { extensions ->
                    workerThreadRef.set(Thread.currentThread())
                    extensions
                },
            )

        extensionsManager =
            ExtensionsManager.getInstanceAsync(
                    context,
                    createFakeCameraProvider(
                        cameraInfo,
                        configuredCameraExecutor = rejectingExecutor,
                    ),
                )[5, TimeUnit.SECONDS]

        val workerThread = workerThreadRef.get()
        assertThat(workerThread).isNotNull()
        assertThat(workerThread!!.name).startsWith("CameraX-extensions_init")
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isTrue()
    }

    @Test
    fun shutdown_terminatesFallbackInitThreadPromptlyAndAllowsReinit() {
        val firstWorkerThreadRef = AtomicReference<Thread>()
        val firstCamera =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                onQuerySupportedExtensions = { extensions ->
                    firstWorkerThreadRef.set(Thread.currentThread())
                    extensions
                },
            )

        extensionsManager =
            ExtensionsManager.getInstanceAsync(context, createFakeCameraProvider(firstCamera))[
                    5, TimeUnit.SECONDS]
        val firstWorkerThread = firstWorkerThreadRef.get()
        assertThat(firstWorkerThread).isNotNull()
        assertThat(firstWorkerThread!!.name).startsWith("CameraX-extensions_init")

        extensionsManager.shutdown()[5, TimeUnit.SECONDS]
        firstWorkerThread.join(5000)
        assertThat(firstWorkerThread.isAlive).isFalse()

        val secondWorkerThreadRef = AtomicReference<Thread>()
        val secondCamera =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.NIGHT),
                onQuerySupportedExtensions = { extensions ->
                    secondWorkerThreadRef.set(Thread.currentThread())
                    extensions
                },
            )
        extensionsManager =
            ExtensionsManager.getInstanceAsync(context, createFakeCameraProvider(secondCamera))[
                    5, TimeUnit.SECONDS]
        val secondWorkerThread = secondWorkerThreadRef.get()
        assertThat(secondWorkerThread).isNotNull()
        assertThat(secondWorkerThread!!.name).startsWith("CameraX-extensions_init")
        assertThat(secondWorkerThread).isNotSameInstanceAs(firstWorkerThread)
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.NIGHT,
                )
            )
            .isTrue()
    }

    @Test
    fun shutdown_duringInFlightFallbackInit_completesAfterInitAndTerminatesThread() {
        val initEntered = CountDownLatch(1)
        val allowInitFinish = CountDownLatch(1)
        val workerThreadRef = AtomicReference<Thread>()
        val camera =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
                onQuerySupportedExtensions = { extensions ->
                    workerThreadRef.set(Thread.currentThread())
                    initEntered.countDown()
                    allowInitFinish.await(5, TimeUnit.SECONDS)
                    extensions
                },
            )

        val initFuture =
            ExtensionsManager.getInstanceAsync(context, createFakeCameraProvider(camera))
        val deinitFuture =
            try {
                assertThat(initEntered.await(5, TimeUnit.SECONDS)).isTrue()

                val tempManager =
                    ExtensionsManager(
                        ExtensionsManager.ExtensionsAvailability.NONE,
                        createFakeCameraProvider(),
                    )
                tempManager.shutdown().also { assertThat(it.isDone).isFalse() }
            } finally {
                allowInitFinish.countDown()
            }
        deinitFuture[5, TimeUnit.SECONDS]
        assertThat(initFuture.isDone).isTrue()

        val workerThread = workerThreadRef.get()
        assertThat(workerThread).isNotNull()
        workerThread!!.join(5000)
        assertThat(workerThread.isAlive).isFalse()
    }

    @Test
    fun shutdown_afterFallbackInitFailure_terminatesFallbackThreadPromptly() {
        val workerThreadRef = AtomicReference<Thread>()
        val failingCamera =
            createCameraInfo(cameraId = "0") {
                workerThreadRef.set(Thread.currentThread())
                throw Error("Simulated fallback failure")
            }

        val exception =
            assertThrows(ExecutionException::class.java) {
                ExtensionsManager.getInstanceAsync(
                        context,
                        createFakeCameraProvider(failingCamera),
                    )[5, TimeUnit.SECONDS]
            }
        assertThat(exception.cause).isInstanceOf(Error::class.java)

        val workerThread = workerThreadRef.get()
        assertThat(workerThread).isNotNull()
        assertThat(workerThread!!.name).startsWith("CameraX-extensions_init")

        // sInitializeFuture was cleared when the fallback init failed; shutdown() still cleans up
        // the lingering FallbackInitExecutor via the initFuture == null path.
        val tempManager =
            ExtensionsManager(
                ExtensionsManager.ExtensionsAvailability.NONE,
                createFakeCameraProvider(),
            )
        tempManager.shutdown()[5, TimeUnit.SECONDS]
        workerThread.join(5000)
        assertThat(workerThread.isAlive).isFalse()
    }

    @Test
    fun getInstanceAsync_whenInterruptedOnDirectExecutor_preservesSingletonAndInterruptFlag() {
        val validCamera =
            createCameraInfo(
                cameraId = "0",
                supportedExtensions = setOf(CameraExtensionMode.BOKEH),
            )
        val provider =
            createFakeCameraProvider(
                validCamera,
                configuredCameraExecutor = CameraXExecutors.directExecutor(),
            )
        val firstFuture =
            try {
                Thread.currentThread().interrupt()
                ExtensionsManager.getInstanceAsync(context, provider).also {
                    assertThat(it.isDone).isTrue()
                    assertThat(Thread.currentThread().isInterrupted).isTrue()
                }
            } finally {
                Thread.interrupted()
            }
        extensionsManager = firstFuture[5, TimeUnit.SECONDS]
        assertThat(ExtensionsManager.getInstanceAsync(context, provider)[5, TimeUnit.SECONDS])
            .isSameInstanceAs(extensionsManager)
    }

    private fun createCameraInfo(
        cameraId: String,
        @CameraSelector.LensFacing lensFacing: Int = CameraSelector.LENS_FACING_BACK,
        supportedExtensions: Set<Int> = emptySet(),
        onIsExtensionSupported: (Int, Set<Int>) -> Boolean = { mode, extensions ->
            extensions.contains(mode)
        },
        onQuerySupportedExtensions: (Set<Int>) -> Set<Int> = { it },
    ): CameraInfoInternal {
        val delegate =
            FakeCameraInfoInternal(cameraId, lensFacing).apply {
                setSupportedExtensions(supportedExtensions)
            }
        return object : ForwardingCameraInfo(delegate) {
            override fun getSupportedExtensions(): Set<Int> =
                onQuerySupportedExtensions(delegate.supportedExtensions)

            override fun isExtensionSupported(extensionMode: Int): Boolean =
                onIsExtensionSupported(extensionMode, delegate.supportedExtensions)
        }
    }

    private fun reloadDeviceQuirks() {
        QuirkSettingsHolder.instance().set(QuirkSettings.withAllQuirksDisabled())
        QuirkSettingsHolder.instance().set(QuirkSettings.withDefaultBehavior())
    }

    private fun createFakeCameraProvider(
        vararg cameraInfos: CameraInfo,
        configuredCameraExecutor: Executor? = null,
    ) =
        object : CameraProvider {
            override val availableCameraInfos: List<CameraInfo>
                get() = cameraInfos.toList()

            override val availableConcurrentCameraInfos: List<List<CameraInfo>>
                get() = emptyList()

            override val isConcurrentCameraModeOn: Boolean = false

            override fun hasCamera(cameraSelector: CameraSelector): Boolean = true

            override fun getConfiguredCameraExecutor(): Executor? = configuredCameraExecutor

            override fun getCameraInfo(cameraSelector: CameraSelector): CameraInfo =
                cameraInfos.first()
        }
}
