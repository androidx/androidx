/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.camera.camera2.impl

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraDevice
import android.view.Surface
import androidx.camera.camera2.adapter.FakeTestUseCase
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.adapter.TestDeferrableSurface
import androidx.camera.camera2.adapter.asListenableFuture
import androidx.camera.camera2.compat.workaround.InactiveSurfaceCloser
import androidx.camera.camera2.compat.workaround.InactiveSurfaceCloserImpl
import androidx.camera.camera2.compat.workaround.NoOpInactiveSurfaceCloser
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.core.UseCase
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.test.core.app.ApplicationProvider
import androidx.testutils.MainDispatcherRule
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class UseCaseSurfaceManagerTest {

    @get:Rule val dispatcherRule = MainDispatcherRule(useCaseThreads.backgroundDispatcher)

    private val testDeferrableSurfaces = mutableListOf<DeferrableSurface>()

    @After
    fun tearDown() {
        testDeferrableSurfaces.forEach {
            if (it is NeverCompletingDeferrableSurface) {
                it.cleanUp()
            } else {
                it.close()
            }
        }
    }

    @Test
    fun setupSurface_deferrableSurfaceClosed_notifyError() = runBlocking {
        // Arrange, create DeferrableSurface and invoke DeferrableSurface#close() immediately to
        // close the Surface and we expect the DeferrableSurface.getSurface() will return a
        // {@link SurfaceClosedException}.
        val testDeferrableSurface1 = createTestDeferrableSurface().also { it.close() }
        val testDeferrableSurface2 = createTestDeferrableSurface().also { it.close() }

        val errorListener =
            object : SessionConfig.ErrorListener {
                val results = mutableListOf<Pair<SessionConfig, SessionConfig.SessionError>>()

                override fun onError(
                    sessionConfig: SessionConfig,
                    error: SessionConfig.SessionError,
                ) {
                    results.add(Pair(sessionConfig, error))
                }
            }

        val fakeTestUseCase1 = createFakeTestUseCase(testDeferrableSurface1, errorListener)
        val fakeTestUseCase2 = createFakeTestUseCase(testDeferrableSurface2, errorListener)

        val fakeGraph = FakeCameraGraph()

        // Act
        createUseCaseSurfaceManagerAndSetupAsync(
                graph = fakeGraph,
                useCases = listOf(fakeTestUseCase1, fakeTestUseCase2),
                surfaceToStreamMap =
                    mapOf(
                        testDeferrableSurface1 to StreamId(0),
                        testDeferrableSurface2 to StreamId(1),
                    ),
            )
            .await()

        // Assert, verify it only reports the SURFACE_NEEDS_RESET error on one SessionConfig
        // at a time.
        assertThat(fakeGraph.setSurfaceResults.size).isEqualTo(0)
        assertThat(errorListener.results.size).isEqualTo(1)
        assertThat(errorListener.results[0].second)
            .isEqualTo(SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET)
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun setupSurface_surfaceUnavailable_doesNotNotifyError() = runBlocking {
        // Arrange, the SurfaceProvider declines the request, e.g. via
        // SurfaceRequest#willNotProvideSurface().
        val unavailableSurface = createFailingDeferrableSurface {
            DeferrableSurface.SurfaceUnavailableException("Surface will not be provided")
        }
        val errorListener = RecordingErrorListener()
        val fakeTestUseCase = createFakeTestUseCase(unavailableSurface, errorListener)
        val fakeGraph = FakeCameraGraph()

        // Act
        val setupResult =
            createUseCaseSurfaceManagerAndSetupAsync(
                    graph = fakeGraph,
                    useCases = listOf(fakeTestUseCase),
                    surfaceToStreamMap = mapOf(unavailableSurface to StreamId(0)),
                    onTimeout = timeoutRecorder,
                )
                .await()

        // Assert, the Surface is not reset to avoid requesting a new Surface indefinitely.
        assertThat(setupResult).isFalse()
        assertThat(fakeGraph.setSurfaceResults).isEmpty()
        assertThat(errorListener.errors).isEmpty()
        assertThat(timeoutRecorder.timeouts).isEmpty()
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun setupSurface_surfaceClosedWhileWaiting_notifyError() =
        runBlocking<Unit> {
            // Arrange, the Surface future fails since the DeferrableSurface is already closed.
            val closedSurface = createFailingDeferrableSurface {
                DeferrableSurface.SurfaceClosedException("DeferrableSurface already closed.", it)
            }
            val errorListener = RecordingErrorListener()
            val fakeTestUseCase = createFakeTestUseCase(closedSurface, errorListener)
            val fakeGraph = FakeCameraGraph()

            // Act
            val setupResult =
                createUseCaseSurfaceManagerAndSetupAsync(
                        graph = fakeGraph,
                        useCases = listOf(fakeTestUseCase),
                        surfaceToStreamMap = mapOf(closedSurface to StreamId(0)),
                        onTimeout = timeoutRecorder,
                    )
                    .await()

            // Assert, the Surface is reset immediately so the UseCase can provide a new Surface.
            assertThat(setupResult).isFalse()
            assertThat(fakeGraph.setSurfaceResults).isEmpty()
            assertThat(errorListener.errors)
                .containsExactly(SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET)
            assertThat(timeoutRecorder.timeouts).isEmpty()
        }

    @Test
    fun setupSurface_surfacesShouldSetToGraph() = runBlocking {
        // Arrange
        val testDeferrableSurface1 = createTestDeferrableSurface()
        val testDeferrableSurface2 = createTestDeferrableSurface()
        val fakeTestUseCase1 = createFakeTestUseCase(testDeferrableSurface1)
        val fakeTestUseCase2 = createFakeTestUseCase(testDeferrableSurface2)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(testDeferrableSurface1 to StreamId(0), testDeferrableSurface2 to StreamId(1))

        // Act
        createUseCaseSurfaceManagerAndSetupAsync(
                graph = fakeGraph,
                useCases = listOf(fakeTestUseCase1, fakeTestUseCase2),
                surfaceToStreamMap = deferrableSurfaceToStreamId,
                onTimeout = timeoutRecorder,
            )
            .await()

        // Assert, 2 surfaces from the fakeTestUseCase1 and fakeTestUseCase2 should be set to the
        // Graph
        assertThat(fakeGraph.setSurfaceResults)
            .isEqualTo(
                deferrableSurfaceToStreamId
                    .map { it.value to (it.key as TestDeferrableSurface).testSurface }
                    .toMap()
            )
        assertThat(timeoutRecorder.timeouts).isEmpty()
    }

    @Test
    fun setupNeverCompleteDeferrableSurface_shouldTimeout() = runBlocking {
        // Arrange
        val neverCompleteDeferrableSurface = createNeverCompletingDeferrableSurface()
        val errorListener = RecordingErrorListener()
        val fakeTestUseCase = createFakeTestUseCase(neverCompleteDeferrableSurface, errorListener)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(neverCompleteDeferrableSurface to StreamId(0))

        // Act
        val setupResult =
            createUseCaseSurfaceManagerAndSetupAsync(
                    graph = fakeGraph,
                    useCases = listOf(fakeTestUseCase),
                    surfaceToStreamMap = deferrableSurfaceToStreamId,
                    timeoutMillis = SHORT_TIMEOUT_MS,
                    onTimeout = timeoutRecorder,
                )
                .await()

        // Assert, the timeout is reported once without resetting the Surface or setting it to the
        // graph.
        assertThat(setupResult).isFalse()
        assertThat(fakeGraph.setSurfaceResults.size).isEqualTo(0)
        assertThat(errorListener.errors).isEmpty()
        assertThat(timeoutRecorder.timeouts).hasSize(1)
        assertThat(timeoutRecorder.timeouts.single())
            .hasMessageThat()
            .contains("$SHORT_TIMEOUT_MS ms")
    }

    @Test
    fun setupWithoutSurfaces_doesNotReportTimeout() = runBlocking {
        // Arrange, e.g. a Preview without a SurfaceProvider does not add its Surface.
        val fakeTestUseCase =
            FakeTestUseCase(FakeUseCaseConfig.Builder().setTargetName("UseCase").useCaseConfig)
                .apply {
                    setupSessionConfig(
                        SessionConfig.Builder().setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                    )
                }
        val fakeGraph = FakeCameraGraph()

        // Act
        val setupResult =
            createUseCaseSurfaceManagerAndSetupAsync(
                    graph = fakeGraph,
                    useCases = listOf(fakeTestUseCase),
                    surfaceToStreamMap = emptyMap(),
                    timeoutMillis = SHORT_TIMEOUT_MS,
                    onTimeout = timeoutRecorder,
                )
                .await()

        // Assert
        assertThat(setupResult).isFalse()
        assertThat(fakeGraph.setSurfaceResults).isEmpty()
        assertThat(timeoutRecorder.timeouts).isEmpty()
    }

    @Test
    fun stopBeforeTimeout_doesNotReportTimeout() = runBlocking {
        // Arrange
        val neverCompleteDeferrableSurface = createNeverCompletingDeferrableSurface()
        val fakeTestUseCase = createFakeTestUseCase(neverCompleteDeferrableSurface)
        val useCaseSurfaceManager = createUseCaseSurfaceManager(listOf(fakeTestUseCase))
        val deferred =
            useCaseSurfaceManager.setupAsync(
                graph = FakeCameraGraph(),
                sessionConfigAdapter = SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                surfaceToStreamMap = mapOf(neverCompleteDeferrableSurface to StreamId(0)),
                timeoutMillis = SHORT_TIMEOUT_MS,
                onTimeout = timeoutRecorder,
            )
        neverCompleteDeferrableSurface.provideSurfaceIsCalledDeferred.await()

        // Act
        useCaseSurfaceManager.stopAsync().await()
        // Wait beyond the timeout to make sure a cancelled setup never reports it.
        delay(SHORT_TIMEOUT_MS * 3)

        // Assert
        assertThat(deferred.isCancelled).isTrue()
        assertThat(timeoutRecorder.timeouts).isEmpty()
    }

    @Test
    fun stopNeverCompleteTask_shouldCancelSurfaceSetup() = runBlocking {
        // Arrange
        val neverCompleteDeferrableSurface = createNeverCompletingDeferrableSurface()
        val errorListener =
            object : SessionConfig.ErrorListener {
                val results = mutableListOf<Pair<SessionConfig, SessionConfig.SessionError>>()

                override fun onError(
                    sessionConfig: SessionConfig,
                    error: SessionConfig.SessionError,
                ) {
                    results.add(Pair(sessionConfig, error))
                }
            }
        val fakeTestUseCase = createFakeTestUseCase(neverCompleteDeferrableSurface, errorListener)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(neverCompleteDeferrableSurface to StreamId(0))
        val useCaseSurfaceManager = createUseCaseSurfaceManager(listOf(fakeTestUseCase))
        val deferred =
            useCaseSurfaceManager.setupAsync(
                graph = fakeGraph,
                sessionConfigAdapter = SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                surfaceToStreamMap = deferrableSurfaceToStreamId,
                timeoutMillis = TimeUnit.SECONDS.toMillis(60),
            )
        neverCompleteDeferrableSurface.provideSurfaceIsCalledDeferred.await()

        // Act.
        useCaseSurfaceManager.stopAsync()

        // Assert, verify no further error/setSurface for the stopped case.
        assertThat(deferred.isCancelled).isTrue()
        assertThat(fakeGraph.setSurfaceResults.size).isEqualTo(0)
        assertThat(errorListener.results.size).isEqualTo(0)
        // The return ListenableFuture of DeferrableSurface#getSurface() should never be cancelled.
        assertThat(neverCompleteDeferrableSurface.surface.isCancelled).isFalse()
    }

    @Test
    fun awaitSetupCompletion_returnsTrueWhenSurfaceSetupCompletedSuccessfully() = runBlocking {
        // Arrange
        val testDeferrableSurface = createTestDeferrableSurface()
        val fakeTestUseCase = createFakeTestUseCase(testDeferrableSurface)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(testDeferrableSurface to StreamId(0))
        val useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(fakeTestUseCase)).apply {
                setupAsync(
                        graph = fakeGraph,
                        sessionConfigAdapter =
                            SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                        surfaceToStreamMap = deferrableSurfaceToStreamId,
                        timeoutMillis = TimeUnit.SECONDS.toMillis(1),
                    )
                    .await()
            }

        // Act & Assert
        assertThat(useCaseSurfaceManager.awaitSetupCompletion()).isTrue()
    }

    @Test
    fun awaitSetupCompletion_returnsFalseWhenSurfaceSetupNotStartedYet() = runBlocking {
        // Arrange
        val useCaseSurfaceManager = createUseCaseSurfaceManager(emptyList())

        // Act & Assert
        assertThat(useCaseSurfaceManager.awaitSetupCompletion()).isFalse()
    }

    @Test
    fun awaitSetupCompletion_returnsFalseWhenSurfaceSetupWithClosedSurface() = runBlocking {
        // Arrange
        val testDeferrableSurface = createTestDeferrableSurface().also { it.close() }
        val fakeTestUseCase = createFakeTestUseCase(testDeferrableSurface)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(testDeferrableSurface to StreamId(0))
        val useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(fakeTestUseCase)).apply {
                setupAsync(
                        graph = fakeGraph,
                        sessionConfigAdapter =
                            SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                        surfaceToStreamMap = deferrableSurfaceToStreamId,
                        timeoutMillis = TimeUnit.SECONDS.toMillis(1),
                    )
                    .await()
            }

        // Act & Assert
        assertThat(useCaseSurfaceManager.awaitSetupCompletion()).isFalse()
    }

    @Test
    fun awaitSetupCompletion_returnsFalseWhenSurfaceSetupWithNullSurface() = runBlocking {
        // Arrange
        val testDeferrableSurface = NullProvidingDeferrableSurface()
        val fakeTestUseCase = createFakeTestUseCase(testDeferrableSurface)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(testDeferrableSurface to StreamId(0))
        val useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(fakeTestUseCase)).apply {
                setupAsync(
                        graph = fakeGraph,
                        sessionConfigAdapter =
                            SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                        surfaceToStreamMap = deferrableSurfaceToStreamId,
                        timeoutMillis = TimeUnit.SECONDS.toMillis(1),
                    )
                    .await()
            }

        // Act & Assert
        assertThat(useCaseSurfaceManager.awaitSetupCompletion()).isFalse()
    }

    @Test
    fun awaitSetupCompletion_returnsFalseWhenStoppedAfterSuccessfulSurfaceSetup() = runBlocking {
        // Arrange
        val testDeferrableSurface = createTestDeferrableSurface()
        val fakeTestUseCase = createFakeTestUseCase(testDeferrableSurface)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(testDeferrableSurface to StreamId(0))
        val useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(fakeTestUseCase)).apply {
                setupAsync(
                        graph = fakeGraph,
                        sessionConfigAdapter =
                            SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                        surfaceToStreamMap = deferrableSurfaceToStreamId,
                        timeoutMillis = TimeUnit.SECONDS.toMillis(1),
                    )
                    .await()
            }
        useCaseSurfaceManager.stopAsync().await()

        // Act & Assert
        assertThat(useCaseSurfaceManager.awaitSetupCompletion()).isFalse()
    }

    @Test
    fun awaitSetupCompletion_returnsFalseAfterStoppedDuringOngoingSurfaceSetup() = runBlocking {
        // Arrange
        val neverCompleteDeferrableSurface = createNeverCompletingDeferrableSurface()
        val fakeTestUseCase = createFakeTestUseCase(neverCompleteDeferrableSurface)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(neverCompleteDeferrableSurface to StreamId(0))
        val useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(fakeTestUseCase)).apply {
                setupAsync(
                    graph = fakeGraph,
                    sessionConfigAdapter = SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                    surfaceToStreamMap = deferrableSurfaceToStreamId,
                    timeoutMillis = TimeUnit.SECONDS.toMillis(1),
                )
            }
        useCaseSurfaceManager.stopAsync().await()

        // Act & Assert
        assertThat(useCaseSurfaceManager.awaitSetupCompletion()).isFalse()
    }

    @Test
    fun awaitSetupCompletion_returnsFalseIfStoppedWhileWaitingForAwaitSetupCompletion() =
        runBlocking {
            // Arrange
            val neverCompleteDeferrableSurface = createNeverCompletingDeferrableSurface()
            val fakeTestUseCase = createFakeTestUseCase(neverCompleteDeferrableSurface)

            val fakeGraph = FakeCameraGraph()
            val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
                mapOf(neverCompleteDeferrableSurface to StreamId(0))
            val useCaseSurfaceManager =
                createUseCaseSurfaceManager(listOf(fakeTestUseCase)).apply {
                    setupAsync(
                        graph = fakeGraph,
                        sessionConfigAdapter =
                            SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                        surfaceToStreamMap = deferrableSurfaceToStreamId,
                        timeoutMillis = TimeUnit.SECONDS.toMillis(1),
                    )
                }
            val isSetupCompleted = async { useCaseSurfaceManager.awaitSetupCompletion() }
            launch { useCaseSurfaceManager.stopAsync() }

            // Act & Assert
            assertThat(isSetupCompleted.await()).isFalse()
        }

    @Test
    fun awaitSetupCompletion_blocksWhenSurfaceSetupIsOngoing(): Unit = runBlocking {
        // Arrange
        val neverCompleteDeferrableSurface = createNeverCompletingDeferrableSurface()

        val fakeTestUseCase = createFakeTestUseCase(neverCompleteDeferrableSurface)

        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(neverCompleteDeferrableSurface to StreamId(0))
        val useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(fakeTestUseCase)).apply {
                setupAsync(
                    graph = fakeGraph,
                    sessionConfigAdapter = SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                    surfaceToStreamMap = deferrableSurfaceToStreamId,
                    timeoutMillis = TimeUnit.SECONDS.toMillis(1),
                )
            }

        // Act & Assert
        assertThrows<TimeoutCancellationException> {
            withTimeout(timeout = 500.milliseconds) { // less than the timeout of setupAsync above
                useCaseSurfaceManager.awaitSetupCompletion()
            }
        }
    }

    @Test
    fun stopAsync_afterSetupAsyncCompletes_leavesZeroUseCountAndCompletesStopDeferred() =
        runBlocking {
            // Arrange
            val testDeferrableSurface = createTestDeferrableSurface()
            val fakeTestUseCase = createFakeTestUseCase(testDeferrableSurface)
            val fakeGraph = FakeCameraGraph()
            val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
                mapOf(testDeferrableSurface to StreamId(0))
            val useCaseSurfaceManager = createUseCaseSurfaceManager(listOf(fakeTestUseCase))

            // Act
            val setupResult =
                useCaseSurfaceManager
                    .setupAsync(
                        graph = fakeGraph,
                        sessionConfigAdapter =
                            SessionConfigAdapter(useCases = listOf(fakeTestUseCase)),
                        surfaceToStreamMap = deferrableSurfaceToStreamId,
                    )
                    .await()
            val stopDeferred = useCaseSurfaceManager.stopAsync()
            stopDeferred.await()

            // Assert
            assertThat(setupResult).isTrue()
            assertThat(stopDeferred.isCompleted).isTrue()
            assertThat(testDeferrableSurface.useCount).isEqualTo(0)
        }

    @Test
    fun stopAsync_duringInFlightSetupAsync_closesInactiveSurfacesAndReturnsFalse() = runBlocking {
        // Arrange
        val surface1 = createTestDeferrableSurface()
        val surface2 = createTestDeferrableSurface()
        val useCase1 = createFakeTestUseCase(surface1)
        val useCase2 = createFakeTestUseCase(surface2)
        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(surface1 to StreamId(0), surface2 to StreamId(1))

        lateinit var useCaseSurfaceManager: UseCaseSurfaceManager
        var stopDeferred: Deferred<Unit>? = null
        val delegateCloser = InactiveSurfaceCloserImpl()
        var closeAllCount = 0
        val racingCloser =
            object : InactiveSurfaceCloser {
                override fun configure(
                    streamId: StreamId,
                    deferrableSurface: DeferrableSurface,
                    graph: CameraGraph,
                ) {
                    // Simulate stopAsync() arriving on another thread while setupAsync() is in
                    // the middle of configuring streams.
                    if (stopDeferred == null) {
                        stopDeferred = useCaseSurfaceManager.stopAsync()
                    }
                    delegateCloser.configure(streamId, deferrableSurface, graph)
                }

                override fun onSurfaceInactive(deferrableSurface: DeferrableSurface) {
                    delegateCloser.onSurfaceInactive(deferrableSurface)
                }

                override fun closeAll() {
                    closeAllCount++
                    delegateCloser.closeAll()
                }
            }

        useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(useCase1, useCase2), racingCloser)

        // Act
        val setupResult =
            useCaseSurfaceManager
                .setupAsync(
                    graph = fakeGraph,
                    sessionConfigAdapter =
                        SessionConfigAdapter(useCases = listOf(useCase1, useCase2)),
                    surfaceToStreamMap = deferrableSurfaceToStreamId,
                )
                .await()

        // Assert
        assertThat(setupResult).isFalse()
        assertThat(stopDeferred).isNotNull()
        assertThat(stopDeferred!!.isCompleted).isTrue()
        assertThat(closeAllCount).isEqualTo(2)
        // Stream 0 was cleared by closeAll() and Stream 1 was skipped by the loop guard
        assertThat(fakeGraph.setSurfaceResults[StreamId(0)]).isNull()
        assertThat(fakeGraph.setSurfaceResults.containsKey(StreamId(1))).isFalse()
        assertThat(surface1.useCount).isEqualTo(0)
        assertThat(surface2.useCount).isEqualTo(0)
    }

    @Test
    fun cancelSetupDeferred_duringInFlightSetupAsync_cleansUpSurfacesAndListener() = runBlocking {
        // Arrange
        val delayedSurface1 = createNeverCompletingDeferrableSurface()
        val surface2 = createTestDeferrableSurface()
        val useCase1 = createFakeTestUseCase(delayedSurface1)
        val useCase2 = createFakeTestUseCase(surface2)
        val fakeGraph = FakeCameraGraph()
        val deferrableSurfaceToStreamId: Map<DeferrableSurface, StreamId> =
            mapOf(delayedSurface1 to StreamId(0), surface2 to StreamId(1))

        var setupDeferred: Deferred<Boolean>? = null
        var closeAllCount = 0
        val cancellingNoOpCloser =
            object : InactiveSurfaceCloser {
                override fun configure(
                    streamId: StreamId,
                    deferrableSurface: DeferrableSurface,
                    graph: CameraGraph,
                ) {
                    setupDeferred?.cancel()
                }

                override fun onSurfaceInactive(deferrableSurface: DeferrableSurface) {}

                override fun closeAll() {
                    closeAllCount++
                }
            }

        val useCaseSurfaceManager =
            createUseCaseSurfaceManager(listOf(useCase1, useCase2), cancellingNoOpCloser)

        // Act: start setupAsync (suspends waiting for delayedSurface1), then complete surface1
        setupDeferred =
            useCaseSurfaceManager.setupAsync(
                graph = fakeGraph,
                sessionConfigAdapter = SessionConfigAdapter(useCases = listOf(useCase1, useCase2)),
                surfaceToStreamMap = deferrableSurfaceToStreamId,
            )
        val realSurface1 = Surface(SurfaceTexture(0))
        delayedSurface1.provideSurfaceDeferred.complete(realSurface1)

        // Assert
        assertThat(useCaseSurfaceManager.awaitSetupCompletion()).isFalse()
        assertThat(closeAllCount).isEqualTo(1)
        assertThat(fakeGraph.setSurfaceResults[StreamId(0)]).isNull()
        assertThat(fakeGraph.setSurfaceResults.containsKey(StreamId(1))).isFalse()
        assertThat(delayedSurface1.useCount).isEqualTo(0)
        assertThat(surface2.useCount).isEqualTo(0)
        realSurface1.release()
    }

    private fun createFakeTestUseCase(
        deferrableSurface: DeferrableSurface,
        errorListener: SessionConfig.ErrorListener? = null,
    ) =
        FakeTestUseCase(FakeUseCaseConfig.Builder().setTargetName("UseCase").useCaseConfig).apply {
            setupSessionConfig(
                SessionConfig.Builder().apply {
                    setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                    addSurface(deferrableSurface)
                    if (errorListener != null) {
                        setErrorListener(errorListener)
                    }
                }
            )
        }

    private fun createTestDeferrableSurface() =
        TestDeferrableSurface().also {
            it.terminationFuture.addListener({ it.cleanUp() }, useCaseThreads.backgroundExecutor)
            testDeferrableSurfaces.add(it)
        }

    private fun createFailingDeferrableSurface(failure: (DeferrableSurface) -> Throwable) =
        FailingDeferrableSurface(failure).also { testDeferrableSurfaces.add(it) }

    private fun createNeverCompletingDeferrableSurface() =
        NeverCompletingDeferrableSurface().also { testDeferrableSurfaces.add(it) }

    private fun createUseCaseSurfaceManager(
        useCase: List<UseCase>,
        inactiveSurfaceCloser: InactiveSurfaceCloser = NoOpInactiveSurfaceCloser,
    ) =
        UseCaseSurfaceManager(
            useCaseThreads,
            CameraPipe(CameraPipe.Config(ApplicationProvider.getApplicationContext())),
            inactiveSurfaceCloser,
            SessionConfigAdapter(useCases = useCase),
        )

    private fun createUseCaseSurfaceManagerAndSetupAsync(
        useCases: List<UseCase>,
        surfaceToStreamMap: Map<DeferrableSurface, StreamId>,
        graph: CameraGraph = FakeCameraGraph(),
        timeoutMillis: Long = TimeUnit.SECONDS.toMillis(5),
        onTimeout: (TimeoutException) -> Unit = {},
    ): Deferred<Boolean> {
        return createUseCaseSurfaceManager(useCases)
            .setupAsync(
                graph = graph,
                sessionConfigAdapter = SessionConfigAdapter(useCases = useCases),
                surfaceToStreamMap = surfaceToStreamMap,
                timeoutMillis = timeoutMillis,
                onTimeout = onTimeout,
            )
    }

    private val timeoutRecorder = TimeoutRecorder()

    class TimeoutRecorder : (TimeoutException) -> Unit {
        val timeouts: MutableList<TimeoutException> = CopyOnWriteArrayList()

        override fun invoke(cause: TimeoutException) {
            timeouts.add(cause)
        }
    }

    class NeverCompletingDeferrableSurface : DeferrableSurface() {
        val provideSurfaceDeferred = CompletableDeferred<Surface>()
        val provideSurfaceIsCalledDeferred = CompletableDeferred<Unit>()

        override fun provideSurface(): ListenableFuture<Surface> {
            try {
                return provideSurfaceDeferred.asListenableFuture()
            } finally {
                provideSurfaceIsCalledDeferred.complete(Unit)
            }
        }

        fun cleanUp() {
            close()
            provideSurfaceDeferred.cancel()
        }
    }

    class FailingDeferrableSurface(private val failure: (DeferrableSurface) -> Throwable) :
        DeferrableSurface() {
        override fun provideSurface(): ListenableFuture<Surface> =
            Futures.immediateFailedFuture(failure(this))
    }

    class RecordingErrorListener : SessionConfig.ErrorListener {
        val errors = mutableListOf<SessionConfig.SessionError>()

        override fun onError(sessionConfig: SessionConfig, error: SessionConfig.SessionError) {
            errors.add(error)
        }
    }

    class NullProvidingDeferrableSurface : DeferrableSurface() {
        val provideSurfaceDeferred = CompletableDeferred<Surface>(null)

        override fun provideSurface(): ListenableFuture<Surface> {
            return provideSurfaceDeferred.asListenableFuture()
        }
    }

    companion object {
        private const val SHORT_TIMEOUT_MS = 100L
        private val executor = MoreExecutors.directExecutor()
        private val useCaseThreads by lazy {
            val dispatcher = executor.asCoroutineDispatcher()
            val cameraScope =
                CoroutineScope(
                    SupervisorJob() + dispatcher + CoroutineName("UseCaseSurfaceManagerTest")
                )

            UseCaseThreads(cameraScope, executor, dispatcher)
        }
    }
}
