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

package androidx.camera.video.internal

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.camera.core.Logger
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraXComponentInitializer
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.video.EncoderProfilesResolverFactory
import androidx.camera.video.internal.utils.CodecUtil
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Runs `camera-video` setup after CameraX has initialized.
 *
 * The setup preloads process-wide data that is otherwise loaded lazily on the first use, often on
 * the main thread while binding a `VideoCapture`. It is best-effort: code that uses the data still
 * loads it on demand if the preload hasn't finished yet.
 *
 * This class is registered in the `camera-video` manifest and is created by CameraX through
 * reflection, so it must keep a public no-argument constructor.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public class VideoComponentInitializer
@VisibleForTesting
internal constructor(private val executor: Executor) : CameraXComponentInitializer {

    public constructor() : this(PRELOAD_EXECUTOR)

    override fun onCameraXInitialized(info: CameraXComponentInitializer.InitializationInfo) {
        try {
            executor.execute { preload(info.cameraInfos) }
        } catch (e: RejectedExecutionException) {
            Logger.w(TAG, "Unable to schedule the preload.", e)
        }
    }

    private fun preload(cameraInfos: List<CameraInfoInternal>) {
        // The preload is best-effort. An uncaught exception here would crash the app, while the
        // same work is retried on demand later, so failures are only logged.
        try {
            // Only enumerates codecs and doesn't create any codec instance.
            CodecUtil.preloadEncoderInfos()
        } catch (e: RuntimeException) {
            Logger.w(TAG, "Failed to preload encoder infos.", e)
        }
        // Resolving the video qualities of a camera queries EncoderProfiles for every quality and
        // can be slow, and the first VideoCapture bind does it on the main thread.
        for (cameraInfo in cameraInfos) {
            try {
                EncoderProfilesResolverFactory.preloadDefaultResolver(cameraInfo)
            } catch (e: RuntimeException) {
                Logger.w(TAG, "Failed to preload video qualities of ${cameraInfo.cameraId}.", e)
            }
        }
    }

    internal companion object {
        private const val TAG = "VideoComponentInit"
        private const val AWAIT_PRELOADS_TIMEOUT_SECONDS = 10L

        /**
         * Runs the preload on the shared CameraX IO threads, one task at a time, so that it
         * occupies at most one of them. It's shared by all instances, since one is created for
         * every CameraX instance that initializes.
         */
        private val PRELOAD_EXECUTOR: Executor =
            CameraXExecutors.newSequentialExecutor(CameraXExecutors.ioExecutor())

        /**
         * Waits until the preloads scheduled so far have finished.
         *
         * Tests that reset the caches filled by the preload call this first, so that a preload
         * started by an earlier test can't fill the caches again afterwards.
         */
        @VisibleForTesting
        internal fun awaitPendingPreloads() {
            val latch = CountDownLatch(1)
            // The executor is sequential, so this runs after the preloads scheduled before it.
            PRELOAD_EXECUTOR.execute { latch.countDown() }
            check(latch.await(AWAIT_PRELOADS_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                "Timed out waiting for the pending preloads."
            }
        }
    }
}
