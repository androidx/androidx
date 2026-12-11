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

import android.os.Build
import androidx.annotation.RestrictTo

/**
 * Internal CameraX extension mode constants and compatibility metadata.
 *
 * These integer values match `androidx.camera.extensions.ExtensionMode` and are used across
 * `camera-core` and camera implementations. Camera2 `CameraExtensionCharacteristics` uses different
 * integer values for these modes; camera implementations must convert at their own boundary.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object CameraExtensionMode {
    /** Normal mode without any specific effect applied. */
    public const val NONE: Int = 0

    /** Bokeh extension mode. */
    public const val BOKEH: Int = 1

    /** HDR extension mode. */
    public const val HDR: Int = 2

    /** Night extension mode. */
    public const val NIGHT: Int = 3

    /** Face retouch extension mode. */
    public const val FACE_RETOUCH: Int = 4

    /** Auto extension mode. */
    public const val AUTO: Int = 5

    /**
     * Minimum Android API level required by CameraX's Camera2 Extensions implementation.
     *
     * API 33+ is required because `CameraExtensionCharacteristics#getAvailableCaptureRequestKeys`
     * is only available starting in API level 33.
     */
    public const val MINIMUM_SUPPORTED_API_LEVEL: Int = Build.VERSION_CODES.TIRAMISU

    /** Returns `true` if [extensionMode] represents an active extension mode (not [NONE]). */
    @JvmStatic public fun isExtensionEnabled(extensionMode: Int): Boolean = extensionMode != NONE
}
