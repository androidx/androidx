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

import android.util.LruCache
import androidx.annotation.GuardedBy
import androidx.annotation.VisibleForTesting
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.video.Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE
import androidx.camera.video.Recorder.VIDEO_RECORDING_TYPE_REGULAR
import androidx.camera.video.internal.encoder.DefaultVideoEncoderFactory
import androidx.camera.video.internal.encoder.VideoEncoderInfo

/** Factory for creating and caching [EncoderProfilesResolver] instances. */
internal object EncoderProfilesResolverFactory {
    @GuardedBy("cache") private val cache = LruCache<CacheKey, EncoderProfilesResolver>(16)
    // Locks for resolvers being created, by key. An entry stays while any caller uses it, so all
    // callers of a key share one lock until the last of them is done.
    @GuardedBy("cache") private val creationLocks = HashMap<CacheKey, KeyLock>()
    // Incremented by clearCache(). A resolver created before a clear, e.g. by a preload started by
    // an earlier test, isn't cached.
    @GuardedBy("cache") private var cacheGeneration = 0

    /** Gets or creates [VideoCapabilities] for the given camera and configuration. */
    @JvmStatic
    fun getResolver(
        cameraInfo: CameraInfo,
        @Recorder.VideoRecordingType videoRecordingType: Int = VIDEO_RECORDING_TYPE_REGULAR,
        @Recorder.VideoCapabilitiesSource
        videoCapabilitiesSource: Int = VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
        videoEncoderInfoFinder: VideoEncoderInfo.Finder = DefaultVideoEncoderFactory.DEFAULT_FINDER,
    ): EncoderProfilesResolver {
        val createResolver by lazy {
            createResolver(
                cameraInfo,
                videoRecordingType,
                videoCapabilitiesSource,
                videoEncoderInfoFinder,
            )
        }

        if (shouldSkipCache(cameraInfo)) {
            return createResolver
        }

        val adapterInfo = cameraInfo as AdapterCameraInfo
        val key =
            CacheKey(
                adapterInfo.cameraId,
                adapterInfo.cameraConfig,
                videoRecordingType,
                videoCapabilitiesSource,
                videoEncoderInfoFinder,
            )

        // Look up and store under the cache lock only. Creating a resolver can be slow, e.g. a
        // background preload of another camera, so it's done under a per-key lock instead. That
        // way a lookup of another key isn't blocked, and a lookup of the same key waits for the
        // in-progress creation instead of repeating it, e.g. a bind on the main thread waits for
        // the preload of the same camera to finish.
        val keyLock =
            synchronized(cache) {
                cache.get(key)?.let {
                    return it
                }
                creationLocks.getOrPut(key) { KeyLock() }.also { it.users++ }
            }
        try {
            synchronized(keyLock) {
                val generation =
                    synchronized(cache) {
                        cache.get(key)?.let {
                            return it
                        }
                        cacheGeneration
                    }
                val resolver = createResolver
                synchronized(cache) {
                    if (generation == cacheGeneration) {
                        cache.put(key, resolver)
                    }
                }
                return resolver
            }
        } finally {
            synchronized(cache) {
                keyLock.users--
                if (keyLock.users == 0) {
                    creationLocks.remove(key)
                }
            }
        }
    }

    /**
     * Returns whether the resolver of a key with [cameraConfig] is being created or waited for.
     * Tests use a new `CameraConfig` per test, so other tests' resolvers don't count.
     */
    @VisibleForTesting
    internal fun hasCreationLock(cameraConfig: Any): Boolean =
        synchronized(cache) { creationLocks.keys.any { it.cameraConfig == cameraConfig } }

    /**
     * Clears the cached resolvers. A resolver that is being created during the clear isn't cached
     * when it completes.
     */
    @VisibleForTesting
    internal fun clearCache() {
        synchronized(cache) {
            cacheGeneration++
            cache.evictAll()
        }
    }

    /**
     * Creates and caches the resolver that a `VideoCapture` bound to [cameraInfo] with the default
     * `CameraConfig` and a default `Recorder` uses, so that the first bind finds it in the cache.
     *
     * Does nothing if the resolver for this camera wouldn't be cached, e.g. for an external camera.
     */
    fun preloadDefaultResolver(cameraInfo: CameraInfoInternal) {
        val adapterInfo = AdapterCameraInfo(cameraInfo, CameraConfigs.defaultConfig())
        if (shouldSkipCache(adapterInfo)) {
            return
        }
        getResolver(adapterInfo)
    }

    private fun createResolver(
        cameraInfo: CameraInfo,
        videoRecordingType: Int,
        videoCapabilitiesSource: Int,
        videoEncoderInfoFinder: VideoEncoderInfo.Finder,
    ): EncoderProfilesResolver {
        val cameraInfoInternal = cameraInfo as CameraInfoInternal
        val qualitySource =
            if (videoRecordingType == Recorder.VIDEO_RECORDING_TYPE_HIGH_SPEED) {
                Quality.QUALITY_SOURCE_HIGH_SPEED
            } else {
                Quality.QUALITY_SOURCE_REGULAR
            }

        val resolvedProvider =
            EncoderProfilesProviderResolver.resolve(
                cameraInfo = cameraInfoInternal,
                videoCapabilitiesSource = videoCapabilitiesSource,
                qualitySource = qualitySource,
                videoEncoderInfoFinder = videoEncoderInfoFinder,
            )

        return EncoderProfilesResolver(
            resolvedProvider,
            qualitySource,
            cameraInfoInternal.supportedDynamicRanges,
        )
    }

    /**
     * Checks whether the video capabilities for a given camera should be cached.
     *
     * Caching is skipped for external cameras or cameras with an unknown lens facing, as their
     * properties may not be stable across device reboots or during camera hot-plugging.
     */
    private fun shouldSkipCache(cameraInfo: CameraInfo): Boolean {
        return if (cameraInfo is AdapterCameraInfo) {
            cameraInfo.isExternalCamera ||
                cameraInfo.lensFacing == CameraSelector.LENS_FACING_UNKNOWN
        } else {
            // If we can't determine the camera properties (e.g., not an AdapterCameraInfo),
            // it's safer to skip caching.
            true
        }
    }

    /** A lock for creating the resolver of one key, shared by all callers of that key. */
    private class KeyLock {
        /** The number of callers that use this lock, guarded by `cache`. */
        var users = 0
    }

    private data class CacheKey(
        val cameraId: String,
        val cameraConfig: Any,
        val videoRecordingType: Int,
        val videoCapabilitiesSource: Int,
        val videoEncoderInfoFinder: VideoEncoderInfo.Finder,
    )
}
