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
import androidx.camera.core.Logger
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraXComponentInitializer
import androidx.camera.video.EncoderProfilesResolverFactory
import androidx.camera.video.internal.utils.CodecUtil
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * Runs `camera-video` setup after CameraX has initialized.
 *
 * The setup preloads process-wide data that is otherwise loaded lazily on the first use, often on
 * the main thread while binding a `VideoCapture`. It is best-effort: code that uses the data still
 * loads it on demand if the preload hasn't finished yet.
 *
 * The preload runs on [CameraXComponentInitializer.InitializationInfo.backgroundExecutor], which
 * may also run camera operations, so it's split into short steps, each submitting the next. It
 * stops when the executor rejects the next step because CameraX is shutting down.
 *
 * CameraX looks up this class by name in `CameraXComponentInitializers` and creates it through
 * reflection, so it must keep its name and a public no-argument constructor.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public class VideoComponentInitializer : CameraXComponentInitializer {

    override fun onCameraXInitialized(info: CameraXComponentInitializer.InitializationInfo) {
        runSteps(info.backgroundExecutor, preloadSteps(info.cameraInfos), index = 0)
    }

    private fun preloadSteps(cameraInfos: List<CameraInfoInternal>): List<Step> =
        listOf(
            // Only enumerates codecs and doesn't create any codec instance.
            Step("encoder infos") { CodecUtil.preloadEncoderInfos() }
        ) +
            // Resolving the video qualities of a camera queries EncoderProfiles for every quality
            // and can be slow, and the first VideoCapture bind does it on the main thread. One step
            // per camera keeps each step short.
            cameraInfos.map { cameraInfo ->
                Step("video qualities of ${cameraInfo.cameraId}") {
                    EncoderProfilesResolverFactory.preloadDefaultResolver(cameraInfo)
                }
            }

    /** Runs the step at [index] on [executor], and then submits the next one. */
    private fun runSteps(executor: Executor, steps: List<Step>, index: Int) {
        if (index >= steps.size) {
            return
        }
        try {
            executor.execute {
                steps[index].run()
                runSteps(executor, steps, index + 1)
            }
        } catch (e: RejectedExecutionException) {
            Logger.d(TAG, "Stopped the preload since CameraX is shutting down.")
        } catch (e: RuntimeException) {
            // E.g. an executor provided by the app that throws something else.
            Logger.w(TAG, "Unable to schedule the preload of ${steps[index].name}.", e)
        }
    }

    /** A preload step. */
    private class Step(val name: String, private val action: () -> Unit) {
        fun run() {
            // The preload is best-effort. An uncaught exception or error here would crash the app,
            // while the same work is retried on demand later, so failures are only logged.
            try {
                action()
            } catch (e: RuntimeException) {
                Logger.w(TAG, "Failed to preload $name.", e)
            } catch (e: LinkageError) {
                Logger.w(TAG, "Failed to preload $name.", e)
            }
        }
    }

    private companion object {
        private const val TAG = "VideoComponentInit"
    }
}
