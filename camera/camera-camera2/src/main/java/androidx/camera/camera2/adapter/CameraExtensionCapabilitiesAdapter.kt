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

package androidx.camera.camera2.adapter

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.util.Pair
import android.util.Range
import android.util.Size
import androidx.annotation.GuardedBy
import androidx.annotation.RequiresApi
import androidx.camera.camera2.pipe.CameraExtensionMetadata
import androidx.camera.core.Logger
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.CameraExtensionMode

/** Adapter for [CameraExtensionCapabilities] that wraps [CameraExtensionMetadata]. */
@RequiresApi(CameraExtensionMode.MINIMUM_SUPPORTED_API_LEVEL)
internal class CameraExtensionCapabilitiesAdapter(
    private val extensionMetadata: CameraExtensionMetadata
) : CameraExtensionCapabilities {
    private val characteristicLock = Any()
    @GuardedBy("characteristicLock")
    private val characteristicCache = mutableMapOf<CameraCharacteristics.Key<*>, Lazy<Any>>()

    private val cachedSupportedCameraOperations: Set<Int> by
        lazy(LazyThreadSafetyMode.PUBLICATION) { super.getSupportedCameraOperations() }

    @Suppress("UNCHECKED_CAST")
    override fun <T> get(key: Any): T? {
        if (key !is CameraCharacteristics.Key<*> || key !in extensionMetadata.keys) {
            return null
        }
        // CameraExtensionCharacteristics.get() incurs binder IPC overhead on every query, so cache
        // the result lazily per (cameraId, mode, key). Cache a sentinel for null/throwing keys
        // (some devices throw AssertionError for missing keys) to avoid repeated IPCs.
        val lazyValue =
            synchronized(characteristicLock) {
                characteristicCache.getOrPut(key) {
                    lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                        val charKey = key as CameraCharacteristics.Key<Any>
                        val value =
                            try {
                                extensionMetadata[charKey]
                            } catch (e: IllegalArgumentException) {
                                Logger.e(
                                    TAG,
                                    "Failed to retrieve extension characteristic: ${key.name}",
                                    e,
                                )
                                null
                            } catch (e: AssertionError) {
                                Logger.e(
                                    TAG,
                                    "Failed to retrieve extension characteristic: ${key.name}",
                                    e,
                                )
                                null
                            }
                        value ?: NULL_SENTINEL
                    }
                }
            }
        val cached = lazyValue.value
        return if (cached === NULL_SENTINEL) null else cloneIfNeeded(cached) as T
    }

    override fun isPostviewSupported(): Boolean =
        try {
            extensionMetadata.isPostviewSupported
        } catch (e: NoSuchMethodError) {
            Logger.e(TAG, "Failed to retrieve postview availability", e)
            false
        }

    override fun isCaptureProcessProgressSupported(): Boolean =
        try {
            extensionMetadata.isCaptureProgressSupported
        } catch (e: IllegalArgumentException) {
            Logger.e(TAG, "Failed to retrieve capture process progress availability", e)
            false
        } catch (e: NoSuchMethodError) {
            Logger.e(TAG, "Failed to retrieve capture process progress availability", e)
            false
        }

    override fun getOutputSizes(format: Int): Set<Size> = extensionMetadata.getOutputSizes(format)

    override fun getOutputSizes(klass: Class<*>): Set<Size> =
        extensionMetadata.getOutputSizes(klass)

    override fun getPostviewSizes(captureSize: Size, format: Int): Set<Size> =
        extensionMetadata.getPostviewSizes(captureSize, format)

    override fun getEstimatedCaptureLatencyRangeMillis(
        captureSize: Size,
        format: Int,
    ): Range<Long>? =
        try {
            extensionMetadata.getEstimatedCaptureLatencyRangeMillis(captureSize, format)
        } catch (e: NoSuchMethodError) {
            Logger.e(TAG, "Failed to retrieve estimated capture latency range", e)
            null
        }

    @AdapterCameraInfo.CameraOperation
    override fun getSupportedCameraOperations(): Set<Int> = cachedSupportedCameraOperations

    override fun getAvailableCaptureRequestKeys(): Set<Any> =
        @Suppress("UNCHECKED_CAST") extensionMetadata.requestKeys as Set<Any>

    override fun getAvailableCaptureResultKeys(): Set<Any> =
        @Suppress("UNCHECKED_CAST") extensionMetadata.resultKeys as Set<Any>

    override fun getAvailableCharacteristicsKeyValues(): List<Pair<Any, Any>> {
        val result = mutableListOf<Pair<Any, Any>>()
        for (key in extensionMetadata.keys) {
            val value = get<Any>(key)
            if (value != null) {
                result.add(Pair.create(key, value))
            }
        }
        return result
    }

    private companion object {
        private const val TAG = "CameraExtCapsAdapter"
        private val NULL_SENTINEL = Any()

        private fun cloneIfNeeded(value: Any): Any =
            when (value) {
                is Rect -> Rect(value)
                is IntArray -> value.clone()
                is LongArray -> value.clone()
                is FloatArray -> value.clone()
                is DoubleArray -> value.clone()
                is BooleanArray -> value.clone()
                is ByteArray -> value.clone()
                is ShortArray -> value.clone()
                is CharArray -> value.clone()
                is Array<*> -> {
                    val cloned = value.clone()
                    if (value.javaClass.componentType == Rect::class.java) {
                        @Suppress("UNCHECKED_CAST") val rectArray = cloned as Array<Rect?>
                        for (i in rectArray.indices) {
                            rectArray[i] = rectArray[i]?.let { Rect(it) }
                        }
                    }
                    cloned
                }
                else -> value
            }
    }
}
