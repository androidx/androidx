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

/**
 * Initializes a CameraX artifact after a [androidx.camera.core.CameraX] instance has initialized
 * successfully.
 *
 * This lets an artifact that depends on `camera-core`, such as `camera-video`, run its own setup
 * with the application [Context] given to CameraX, without adding a public API. An artifact
 * registers an implementation by adding a `meta-data` entry to [MetadataHolderService] in its
 * `AndroidManifest.xml`. The entry name is the fully-qualified class name of the implementation and
 * the value is [METADATA_VALUE]:
 * ```
 * <service
 *     android:name="androidx.camera.core.impl.MetadataHolderService"
 *     android:enabled="false"
 *     android:exported="false"
 *     tools:ignore="Instantiatable,MissingServiceExportedEqualsTrue"
 *     tools:node="merge">
 *     <meta-data
 *         android:name="com.example.MyComponentInitializer"
 *         android:value="androidx.camera.core.impl.CameraXComponentInitializer" />
 * </service>
 * ```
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
     * Called on a background thread after a CameraX instance has initialized successfully.
     *
     * Implementations must not block. Start any work that may take a while, e.g. system queries or
     * loading data, on a background executor and return. Prefer a sequential executor on
     * [androidx.camera.core.impl.utils.executor.CameraXExecutors.ioExecutor], so that the work
     * occupies at most one of its few shared threads, and keep the work short and bounded. Don't
     * use the CameraX camera executor or scheduler handler, which drive camera operations. The
     * [InitializationInfo.appContext] must only be used for process-wide work that doesn't depend
     * on caller identity, such as loading caches or databases. Work tied to caller identity, such
     * as audio attribution, must keep using the [Context] passed to the relevant API by the caller.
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
     */
    public class InitializationInfo(
        public val appContext: Context,
        public val cameraInfos: List<CameraInfoInternal>,
    )

    public companion object {
        /** The `meta-data` value that marks an entry as a [CameraXComponentInitializer]. */
        public const val METADATA_VALUE: String =
            "androidx.camera.core.impl.CameraXComponentInitializer"
    }
}
