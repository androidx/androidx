/*
 * Copyright 2019 The Android Open Source Project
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

import androidx.camera.core.CameraInfo
import androidx.camera.core.Logger
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfigProviderFilter
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.Identifier
import androidx.camera.extensions.internal.compat.quirk.DeviceQuirks
import androidx.camera.extensions.internal.compat.quirk.ExtensionDisabledQuirk
import androidx.core.util.Preconditions

private const val QUERY_TAG = "ExtensionsQuery"

/**
 * Runs a camera-extension capability query, catching [Exception] (including checked
 * [android.hardware.camera2.CameraAccessException]) and IPC [AssertionError] failures so broken
 * vendor services degrade cleanly instead of crashing callers.
 */
internal inline fun <T> queryCameraExtensionOrDefault(
    cameraId: String,
    operation: String,
    defaultValue: T,
    onError: () -> Unit = {},
    block: () -> T,
): T =
    try {
        block()
    } catch (e: Exception) {
        Logger.e(QUERY_TAG, "Failed to $operation for camera $cameraId", e)
        onError()
        defaultValue
    } catch (e: AssertionError) {
        Logger.e(QUERY_TAG, "Failed to $operation for camera $cameraId", e)
        onError()
        defaultValue
    }

/**
 * A [CameraConfigProviderFilter] that filters cameras by whether they support the given
 * [extensionMode] and resolves their [ExtensionsConfig] cleanly inside `camera-extensions`.
 */
internal class ExtensionCameraFilter(
    internal val extensionMode: Int,
    private val extensionDisabledQuirk: ExtensionDisabledQuirk? =
        DeviceQuirks.get(ExtensionDisabledQuirk::class.java),
    private val unavailableCameraIds: Set<String> = emptySet(),
    private val unavailableCameraModes: Map<String, Set<Int>> = emptyMap(),
) : CameraConfigProviderFilter {
    private val id: Identifier = ExtensionsConfig.getCompatibilityId(extensionMode)

    override fun getIdentifier(): Identifier = id

    override fun filter(cameraInfos: List<CameraInfo>): List<CameraInfo> {
        val result = ArrayList<CameraInfo>()
        for (cameraInfo in cameraInfos) {
            Preconditions.checkArgument(
                cameraInfo is CameraInfoInternal,
                "The camera info doesn't contain internal implementation.",
            )
            if (isExtensionAvailable(cameraInfo as CameraInfoInternal)) {
                result.add(cameraInfo)
            }
        }
        return result
    }

    override fun getCameraConfig(cameraInfo: CameraInfo): CameraConfig? {
        Preconditions.checkArgument(
            cameraInfo is CameraInfoInternal,
            "The camera info doesn't contain internal implementation.",
        )
        val cameraInfoInternal = cameraInfo as CameraInfoInternal
        if (!isExtensionAvailable(cameraInfoInternal)) {
            return null
        }
        val capabilities =
            Preconditions.checkNotNull(
                cameraInfoInternal.getCameraExtensionCapabilities(extensionMode),
                "CameraExtensionCapabilities cannot be null for supported mode $extensionMode",
            )
        return ExtensionsConfig.create(extensionMode, capabilities)
    }

    private fun isExtensionAvailable(cameraInfoInternal: CameraInfoInternal): Boolean {
        val cameraId = cameraInfoInternal.cameraId
        if (
            cameraId in unavailableCameraIds ||
                extensionMode in unavailableCameraModes[cameraId].orEmpty()
        ) {
            return false
        }
        if (extensionDisabledQuirk?.shouldDisableExtension(cameraId, extensionMode) == true) {
            return false
        }
        return queryCameraExtensionOrDefault(
            cameraId = cameraId,
            operation = "check extension $extensionMode support",
            defaultValue = false,
        ) {
            cameraInfoInternal.isExtensionSupported(extensionMode)
        }
    }

    // Equality intentionally depends only on extensionMode so selectors remain comparable; there
    // is only a single process-wide ExtensionsManager populating unavailable camera/mode sets.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExtensionCameraFilter) return false
        return extensionMode == other.extensionMode
    }

    override fun hashCode(): Int = extensionMode.hashCode()
}
