/*
 * Copyright 2023 The Android Open Source Project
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

import android.content.Context
import androidx.camera.camera2.impl.Camera2Logger
import androidx.camera.camera2.impl.CameraInteropStateCallbackRepository
import androidx.camera.camera2.internal.toDoNotDisturbInitializationExceptionOrNull
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.core.Debug
import androidx.camera.camera2.pipe.core.SystemTimeSource
import androidx.camera.camera2.pipe.core.Timestamps
import androidx.camera.camera2.pipe.core.Timestamps.formatMs
import androidx.camera.camera2.pipe.core.Timestamps.measureNow
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.impl.CameraFactory
import androidx.camera.core.impl.CameraThreadConfig
import androidx.camera.core.impl.utils.ContextUtil
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.StreamSpecsCalculator
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The [CameraFactoryProvider] is responsible for creating the root dagger component that is used to
 * share resources across Camera instances. There should generally be one [CameraFactoryProvider]
 * instance per CameraX instance.
 */
public class CameraFactoryProvider(
    private val sharedCameraPipe: CameraPipe? = null,
    sharedAppContext: Context? = null,
    private val sharedThreadConfig: CameraThreadConfig? = null,
) : CameraFactory.Provider {
    private val sharedAppContext: Context? = sharedAppContext?.let {
        ContextUtil.getPersistentApplicationContext(it)
    }

    override fun newInstance(
        context: Context,
        threadConfig: CameraThreadConfig,
        availableCamerasLimiter: CameraSelector?,
        cameraOpenRetryMaxTimeoutInMs: Long,
        cameraXConfig: CameraXConfig?,
        streamSpecsCalculator: StreamSpecsCalculator,
    ): CameraFactory {

        val openRetryMaxTimeout =
            if (cameraOpenRetryMaxTimeoutInMs == -1L) null
            else cameraOpenRetryMaxTimeoutInMs.milliseconds

        val effectiveThreadConfig = sharedThreadConfig ?: threadConfig
        // Detected here so CameraFactoryAdapter can safely shut down CameraPipe. The user's
        // executor is still used everywhere, as requested via CameraXConfig.
        val isDirectExecutor = isDirectExecutor(effectiveThreadConfig.cameraExecutor)
        val sequentialCameraExecutor =
            CameraXExecutors.newSequentialExecutor(effectiveThreadConfig.cameraExecutor)

        val appContext = sharedAppContext ?: ContextUtil.getPersistentApplicationContext(context)
        val interopCallbacks = CameraInteropStateCallbackRepository()

        val lazyCameraPipe = lazy {
            if (sharedCameraPipe != null) {
                Camera2Logger.debug { "Using shared a $sharedCameraPipe instance." }
                sharedCameraPipe
            } else {
                createCameraPipe(
                    appContext,
                    sequentialCameraExecutor,
                    interopCallbacks,
                    openRetryMaxTimeout,
                )
            }
        }

        return try {
            CameraFactoryAdapter(
                lazyCameraPipe,
                appContext,
                effectiveThreadConfig,
                interopCallbacks,
                availableCamerasLimiter,
                streamSpecsCalculator,
                cameraXConfig ?: CameraXConfig.Builder().build(),
                isDirectExecutor,
                sequentialCameraExecutor,
                isSharedCameraPipe = sharedCameraPipe != null,
            )
        } catch (e: Exception) {
            val mappedException = e.toDoNotDisturbInitializationExceptionOrNull() ?: e
            if (sharedCameraPipe == null && lazyCameraPipe.isInitialized()) {
                try {
                    lazyCameraPipe.value.shutdown()
                } catch (shutdownException: Exception) {
                    mappedException.addSuppressed(shutdownException)
                }
            }
            throw mappedException
        }
    }

    private fun createCameraPipe(
        context: Context,
        defaultCameraExecutor: Executor,
        interopCallbacks: CameraInteropStateCallbackRepository,
        openRetryMaxTimeout: Duration?,
    ): CameraPipe =
        Debug.trace("Create CameraPipe") {
            val timeSource = SystemTimeSource()
            val start = Timestamps.now(timeSource)

            val cameraPipe =
                CameraPipe(
                    CameraPipe.Config(
                        appContext = context,
                        threadConfig =
                            CameraPipe.ThreadConfig(
                                // This executor should be single-threaded or a sequential executor
                                // to avoid bugs on various API levels (29 ~ 34). See b/446771606
                                // for more details.
                                defaultCameraExecutor = defaultCameraExecutor
                            ),
                        cameraInteropConfig =
                            CameraPipe.CameraInteropConfig(
                                interopCallbacks.deviceStateCallback,
                                interopCallbacks.sessionStateCallback,
                                openRetryMaxTimeout,
                            ),
                        flags = CameraPipe.Flags(),
                    )
                )
            Camera2Logger.debug {
                "Created CameraPipe in ${start.measureNow(timeSource).formatMs()}"
            }
            cameraPipe
        }

    /**
     * Returns true if [executor] executes tasks synchronously on the calling thread (for example,
     * [CameraXExecutors.directExecutor], Guava's `MoreExecutors.directExecutor()`, or a custom
     * `Executor { it.run() }`).
     *
     * Checks both `Thread.currentThread() === callerThread` and `inExecute` so that a warm
     * multi-threaded background pool cannot race with `execute()` and be misclassified as a direct
     * executor. A false positive (e.g. a saturated pool using `CallerRunsPolicy`) is harmless: it
     * only makes [CameraFactoryAdapter] shut down CameraPipe asynchronously.
     */
    private fun isDirectExecutor(executor: Executor): Boolean {
        if (executor === CameraXExecutors.directExecutor()) {
            return true
        }
        val callerThread = Thread.currentThread()
        val inExecute = AtomicBoolean(true)
        val ranInline = AtomicBoolean(false)
        try {
            executor.execute {
                if (Thread.currentThread() === callerThread && inExecute.get()) {
                    ranInline.set(true)
                }
            }
        } catch (_: Exception) {
            return false
        } finally {
            inExecute.set(false)
        }
        return ranInline.get()
    }
}
