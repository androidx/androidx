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

package androidx.camera.video

import androidx.camera.core.CameraSelector
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.EncoderProfilesProvider
import androidx.camera.core.impl.EncoderProfilesProxy
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_REGULAR
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeVideoEncoderInfo
import androidx.camera.video.internal.encoder.FakeVideoEncoderFactory
import androidx.camera.video.internal.encoder.VideoEncoderInfo
import com.google.common.truth.Truth.assertThat
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class EncoderProfilesResolverFactoryTest {

    private val videoEncoderInfoFinder: VideoEncoderInfo.Finder = VideoEncoderInfo.Finder {
        FakeVideoEncoderInfo()
    }

    private val blockingProviders = mutableListOf<BlockingEncoderProfilesProvider>()
    private val startedCalls = mutableListOf<ThreadCall>()

    @Before
    fun setUp() {
        EncoderProfilesResolverFactory.clearCache()
    }

    @After
    fun tearDown() {
        // Release and join the background calls even if the test failed early, so that none of them
        // stays blocked and holds a creation lock in a later test.
        blockingProviders.forEach { it.release.countDown() }
        startedCalls.forEach { it.thread.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS)) }
    }

    @Test
    fun getResolver_returnsCachedInstanceForSameCamera() {
        val cameraInfo =
            AdapterCameraInfo(
                FakeCameraInfoInternal("0", CameraSelector.LENS_FACING_BACK),
                FakeCameraConfig(),
            )

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )

        assertThat(capabilities1).isSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_returnsNewInstanceForDifferentCamera() {
        val cameraInfo1 =
            AdapterCameraInfo(
                FakeCameraInfoInternal("0", CameraSelector.LENS_FACING_BACK),
                FakeCameraConfig(),
            )
        val cameraInfo2 =
            AdapterCameraInfo(
                FakeCameraInfoInternal("1", CameraSelector.LENS_FACING_BACK),
                FakeCameraConfig(),
            )

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo1,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo2,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )

        assertThat(capabilities1).isNotSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_returnsCachedInstanceForDifferentCameraInfoWithSameIdAndConfig() {
        val cameraConfig = FakeCameraConfig()
        val cameraInfo1 =
            AdapterCameraInfo(
                FakeCameraInfoInternal("0", CameraSelector.LENS_FACING_BACK),
                cameraConfig,
            )
        val cameraInfo2 =
            AdapterCameraInfo(
                FakeCameraInfoInternal("0", CameraSelector.LENS_FACING_BACK),
                cameraConfig,
            )

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo1,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo2,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )

        assertThat(capabilities1).isSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_returnsNewInstanceForDifferentRecordingType() {
        val cameraInfo =
            AdapterCameraInfo(
                FakeCameraInfoInternal("0", CameraSelector.LENS_FACING_BACK),
                FakeCameraConfig(),
            )

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_HIGH_SPEED,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )

        assertThat(capabilities1).isNotSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_returnsNewInstanceForDifferentSource() {
        val cameraInfo =
            AdapterCameraInfo(
                FakeCameraInfoInternal("0", CameraSelector.LENS_FACING_BACK),
                FakeCameraConfig(),
            )

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES,
                videoEncoderInfoFinder,
            )

        assertThat(capabilities1).isNotSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_doesNotCacheForExternalCamera() {
        val cameraInfo =
            AdapterCameraInfo(
                FakeCameraInfoInternal("external", CameraSelector.LENS_FACING_EXTERNAL),
                FakeCameraConfig(),
            )

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )

        assertThat(capabilities1).isNotSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_doesNotCacheForUnknownLensFacingCamera() {
        val cameraInfo =
            AdapterCameraInfo(
                FakeCameraInfoInternal("unknown", CameraSelector.LENS_FACING_UNKNOWN),
                FakeCameraConfig(),
            )

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )

        assertThat(capabilities1).isNotSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_returnsDifferentInstancesForDifferentCameraConfigs() {
        val cameraInfo1 = AdapterCameraInfo(FakeCameraInfoInternal("0"), FakeCameraConfig())
        val cameraInfo2 = AdapterCameraInfo(FakeCameraInfoInternal("0"), FakeCameraConfig())

        val capabilities1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo1,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )
        val capabilities2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo2,
                Recorder.VIDEO_RECORDING_TYPE_REGULAR,
                Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                videoEncoderInfoFinder,
            )

        // Assert
        assertThat(capabilities1).isNotSameInstanceAs(capabilities2)
    }

    @Test
    fun getResolver_findersFromSameFactory_returnsCachedInstance() {
        val cameraInfo = AdapterCameraInfo(FakeCameraInfoInternal("0"), FakeCameraConfig())
        val factory = createVideoEncoderFactory()

        val resolver1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                videoEncoderInfoFinder = VideoEncoderInfo.Finder.from(factory),
            )
        val resolver2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                videoEncoderInfoFinder = VideoEncoderInfo.Finder.from(factory),
            )

        assertThat(resolver1).isSameInstanceAs(resolver2)
    }

    @Test
    fun getResolver_findersFromDifferentFactories_returnsDifferentInstances() {
        val cameraInfo = AdapterCameraInfo(FakeCameraInfoInternal("0"), FakeCameraConfig())

        val resolver1 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                videoEncoderInfoFinder = VideoEncoderInfo.Finder.from(createVideoEncoderFactory()),
            )
        val resolver2 =
            EncoderProfilesResolverFactory.getResolver(
                cameraInfo,
                videoEncoderInfoFinder = VideoEncoderInfo.Finder.from(createVideoEncoderFactory()),
            )

        assertThat(resolver1).isNotSameInstanceAs(resolver2)
    }

    @Test
    fun recordersWithSameVideoEncoderFactory_shareCachedResolver() {
        val cameraInfo = AdapterCameraInfo(FakeCameraInfoInternal("0"), FakeCameraConfig())
        val factory = createVideoEncoderFactory()

        val resolver1 =
            Recorder.Builder()
                .setVideoEncoderFactory(factory)
                .build()
                .getEncoderProfilesResolver(cameraInfo, SESSION_TYPE_REGULAR)
        val resolver2 =
            Recorder.Builder()
                .setVideoEncoderFactory(factory)
                .build()
                .getEncoderProfilesResolver(cameraInfo, SESSION_TYPE_REGULAR)

        assertThat(resolver1).isSameInstanceAs(resolver2)
    }

    @Test
    fun getResolver_differentKeys_doNotBlockEachOther() {
        // Arrange: the creation for camera1 blocks until it's released.
        val blockingProvider = createBlockingProvider()
        val cameraInfo1 = createCameraInfo("0", blockingProvider)
        val cameraInfo2 = createCameraInfo("1")
        val blockedCall = startGetResolver(cameraInfo1)
        assertThat(blockingProvider.entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()

        // Act: get the resolver of camera2 while camera1 is still being created.
        val resolver2 = getResolver(cameraInfo2)

        // Assert.
        assertThat(resolver2).isNotNull()
        assertThat(blockedCall.isDone).isFalse()
        blockingProvider.release.countDown()
        assertThat(blockedCall.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNotNull()
    }

    @Test
    fun getResolver_sameKeyConcurrently_createsResolverOnce() {
        // Arrange: the first call blocks in the middle of creating the resolver.
        val blockingProvider = createBlockingProvider()
        val cameraInfo = createCameraInfo("0", blockingProvider)
        val firstCall = startGetResolver(cameraInfo)
        assertThat(blockingProvider.entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()

        // Act: a second call for the same key waits for the first one.
        val secondCall = startGetResolver(cameraInfo)
        awaitBlocked(secondCall)
        blockingProvider.release.countDown()

        // Assert: only the first call created the resolver, and both got the same instance.
        val resolver1 = firstCall.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        val resolver2 = secondCall.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(resolver2).isSameInstanceAs(resolver1)
        assertThat(blockingProvider.callingThreads).containsExactly(firstCall.thread)
        assertThat(EncoderProfilesResolverFactory.hasCreationLock(cameraInfo.cameraConfig))
            .isFalse()
    }

    @Test
    fun getResolver_creationFails_waitingCallerRetriesAndSucceeds() {
        // Arrange: the first creation blocks and then fails.
        val blockingProvider = createBlockingProvider(failFirstCreation = true)
        val cameraInfo = createCameraInfo("0", blockingProvider)
        val failingCall = startGetResolver(cameraInfo)
        assertThat(blockingProvider.entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
        val waitingCall = startGetResolver(cameraInfo)
        awaitBlocked(waitingCall)

        // Act.
        blockingProvider.release.countDown()

        // Assert: the waiting call creates the resolver, which is then cached.
        assertThrows(ExecutionException::class.java) {
            failingCall.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
        val resolver = waitingCall.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(getResolver(cameraInfo)).isSameInstanceAs(resolver)
        assertThat(EncoderProfilesResolverFactory.hasCreationLock(cameraInfo.cameraConfig))
            .isFalse()
    }

    @Test
    fun clearCache_duringCreation_doesNotCacheTheResolver() {
        // Arrange: a creation that is blocked until it's released.
        val blockingProvider = createBlockingProvider()
        val cameraInfo = createCameraInfo("0", blockingProvider)
        val blockedCall = startGetResolver(cameraInfo)
        assertThat(blockingProvider.entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()

        // Act: clear the cache while the resolver is being created.
        EncoderProfilesResolverFactory.clearCache()
        blockingProvider.release.countDown()
        val staleResolver = blockedCall.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)

        // Assert: the resolver created before the clear isn't cached.
        assertThat(getResolver(cameraInfo)).isNotSameInstanceAs(staleResolver)
    }

    private fun createCameraInfo(
        cameraId: String,
        encoderProfilesProvider: EncoderProfilesProvider? = null,
    ): AdapterCameraInfo {
        val cameraInfoInternal =
            FakeCameraInfoInternal(cameraId, CameraSelector.LENS_FACING_BACK).apply {
                encoderProfilesProvider?.let { setEncoderProfilesProvider(it) }
            }
        // A new CameraConfig makes a cache key that no other test uses.
        return AdapterCameraInfo(cameraInfoInternal, FakeCameraConfig())
    }

    private fun getResolver(cameraInfo: AdapterCameraInfo) =
        EncoderProfilesResolverFactory.getResolver(
            cameraInfo,
            videoEncoderInfoFinder = videoEncoderInfoFinder,
        )

    private fun createBlockingProvider(failFirstCreation: Boolean = false) =
        BlockingEncoderProfilesProvider(failFirstCreation).also { blockingProviders.add(it) }

    private fun startGetResolver(cameraInfo: AdapterCameraInfo): ThreadCall {
        val future = FutureTask { getResolver(cameraInfo) }
        val thread = Thread(future).apply { start() }
        return ThreadCall(thread, future).also { startedCalls.add(it) }
    }

    /** Waits until [call] is blocked on a lock, i.e. waiting for another creation. */
    private fun awaitBlocked(call: ThreadCall) {
        // TimeSource.Monotonic is used since SystemClock doesn't advance in Robolectric's paused
        // looper mode.
        val deadline = TimeSource.Monotonic.markNow() + TIMEOUT_SECONDS.seconds
        while (call.thread.state != Thread.State.BLOCKED) {
            check(!call.isDone) { "The call finished without blocking." }
            check(!deadline.hasPassedNow()) { "The call isn't blocked." }
            Thread.yield()
        }
    }

    private class ThreadCall(
        val thread: Thread,
        private val future: FutureTask<EncoderProfilesResolver>,
    ) : Future<EncoderProfilesResolver> by future

    /**
     * An [EncoderProfilesProvider] that blocks the first caller until [release] is counted down,
     * and records the threads that query it.
     */
    private class BlockingEncoderProfilesProvider(private val failFirstCreation: Boolean = false) :
        EncoderProfilesProvider {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val callingThreads: MutableSet<Thread> = Collections.synchronizedSet(mutableSetOf())
        private val firstThread = AtomicReference<Thread>()

        override fun hasProfile(quality: Int): Boolean {
            onQuery()
            return false
        }

        override fun getAll(quality: Int): EncoderProfilesProxy? {
            onQuery()
            return null
        }

        private fun onQuery() {
            val thread = Thread.currentThread()
            callingThreads.add(thread)
            if (firstThread.compareAndSet(null, thread)) {
                entered.countDown()
                check(release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "Not released." }
                if (failFirstCreation) {
                    throw IllegalStateException("Expected failure")
                }
            }
        }
    }

    private fun createVideoEncoderFactory() = FakeVideoEncoderFactory { _, _ ->
        throw UnsupportedOperationException()
    }

    private companion object {
        private const val TIMEOUT_SECONDS = 5L
    }
}
