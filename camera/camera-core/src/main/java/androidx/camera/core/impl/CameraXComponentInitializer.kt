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

package androidx.camera.core.impl

import android.content.Context
import androidx.annotation.RestrictTo
import java.util.concurrent.Executor

/**
 * Initializes a CameraX artifact after a [androidx.camera.core.CameraX] instance has initialized
 * successfully.
 *
 * This lets an artifact that depends on `camera-core`, such as `camera-video`, run its own setup
 * with the application [Context] given to CameraX, without adding a public API. CameraX looks up
 * the implementations by class name, from a list of the known artifacts in
 * [CameraXComponentInitializers], and skips the classes of artifacts that the app doesn't include.
 *
 * Implementations must have a public no-argument constructor. A new instance is created and
 * [onCameraXInitialized] is called for every CameraX instance that initializes, so implementations
 * must be idempotent. Calls for different CameraX instances may run concurrently, so
 * implementations must also be thread-safe.
 *
 * The notification is fire-and-forget: it isn't part of CameraX initialization, so CameraX doesn't
 * wait for it and isn't affected if it fails. There's also no ordering guarantee against callers of
 * CameraX initialization, e.g. `ProcessCameraProvider.getInstance()`, so the artifact's own code
 * may run before or during [onCameraXInitialized]. An artifact that needs the result of its setup
 * must expose its own readiness, e.g. a future, and handle the case where the setup hasn't finished
 * yet, e.g. with a bounded wait and a fallback.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface CameraXComponentInitializer {

    /**
     * Called after a CameraX instance has initialized successfully, on the CameraX camera executor.
     *
     * Implementations must not block, since the camera executor drives camera operations. Start any
     * work that may take a while, e.g. system queries or loading data, on
     * [InitializationInfo.backgroundExecutor] and return, so that the work is tied to the CameraX
     * instance. The [InitializationInfo.appContext] must only be used for process-wide work that
     * doesn't depend on caller identity, such as loading caches or databases. Work tied to caller
     * identity, such as audio attribution, must keep using the [Context] passed to the relevant API
     * by the caller.
     *
     * @param info information about the CameraX instance that has initialized.
     */
    public fun onCameraXInitialized(info: InitializationInfo)

    /**
     * Information about a CameraX instance that has initialized.
     *
     * @property appContext the application context. It doesn't carry the attribution tag or device
     *   ID of the context that CameraX was initialized with.
     * @property cameraInfos the cameras available when the CameraX instance finished initializing.
     *   Cameras can be added or removed later, e.g. external cameras, so this is a snapshot.
     * @property backgroundExecutor the executor for the initializer's background work. Tasks run on
     *   the camera executor set with `CameraXConfig.Builder.setCameraExecutor()`, e.g. a managed
     *   executor in tests, unless it runs tasks inline. Otherwise they run on a background-priority
     *   thread owned by CameraX, which exits when idle. The executor may run camera operations too,
     *   so split long work into short tasks, each submitting the next. It rejects tasks once the
     *   CameraX instance starts to shut down, and CameraX waits for the tasks on its own thread to
     *   finish before it shuts down the cameras.
     */
    public class InitializationInfo(
        public val appContext: Context,
        public val cameraInfos: List<CameraInfoInternal>,
        public val backgroundExecutor: Executor,
    )
}
