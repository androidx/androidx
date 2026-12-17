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

import android.media.CamcorderProfile
import android.media.CamcorderProfile.QUALITY_HIGH
import android.media.CamcorderProfile.QUALITY_LOW
import android.media.EncoderProfiles
import android.os.Build
import androidx.annotation.GuardedBy
import androidx.annotation.Nullable
import androidx.annotation.RequiresApi
import androidx.camera.camera2.compat.quirk.CamcorderProfileResolutionQuirk
import androidx.camera.camera2.compat.quirk.DeviceQuirks
import androidx.camera.camera2.compat.quirk.InvalidVideoProfilesQuirk
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.core.Logger
import androidx.camera.core.impl.EncoderProfilesProvider
import androidx.camera.core.impl.EncoderProfilesProvider.QUALITY_HIGH_TO_LOW
import androidx.camera.core.impl.EncoderProfilesProxy
import androidx.camera.core.impl.Quirks
import androidx.camera.core.impl.compat.EncoderProfilesProxyCompat

/** Adapt the [EncoderProfilesProvider] interface to [CameraPipe]. */
public class EncoderProfilesProviderAdapter(
    private val cameraIdString: String,
    private val cameraQuirks: Quirks,
) : EncoderProfilesProvider {
    private val hasValidCameraId: Boolean
    private val cameraId: Int
    // The cache is shared by every user of this camera's provider, e.g. SupportedSurfaceCombination
    // and camera-video, which may query it from different threads.
    private val lock = Any()
    @GuardedBy("lock")
    private val mEncoderProfilesCache: MutableMap<Int, EncoderProfilesProxy?> = mutableMapOf()

    init {
        var hasValidCameraId = false
        var intCameraId = -1
        try {
            intCameraId = cameraIdString.toInt()
            hasValidCameraId = true
        } catch (e: NumberFormatException) {
            Logger.w(
                TAG,
                "Camera id is not an integer:  $cameraIdString, unable to create" +
                    " EncoderProfilesProviderAdapter.",
            )
        }
        this.hasValidCameraId = hasValidCameraId
        cameraId = intCameraId
    }

    override fun hasProfile(quality: Int): Boolean {
        if (!hasValidCameraId) {
            return false
        }

        return getAll(quality) != null
    }

    override fun getAll(quality: Int): EncoderProfilesProxy? {
        if (!hasValidCameraId) {
            return null
        }
        if (!CamcorderProfile.hasProfile(cameraId, quality)) {
            return null
        }

        // Cache the value on first query, and reuse the result in subsequent queries. The profiles
        // are computed outside the lock so that slow system queries don't block readers of other
        // qualities. Concurrent first queries may compute the same profiles twice, which is
        // harmless, and the first stored value wins.
        synchronized(lock) {
            if (mEncoderProfilesCache.containsKey(quality)) {
                return mEncoderProfilesCache[quality]
            }
        }
        var profiles = getProfilesInternal(quality)
        if (profiles != null && !isEncoderProfilesResolutionValidInQuirk(quality, profiles)) {
            profiles =
                when (quality) {
                    QUALITY_HIGH -> findHighestQualityProfiles()
                    QUALITY_LOW -> findLowestQualityProfiles()
                    else -> null
                }
        }
        synchronized(lock) {
            if (mEncoderProfilesCache.containsKey(quality)) {
                return mEncoderProfilesCache[quality]
            }
            mEncoderProfilesCache[quality] = profiles
        }
        return profiles
    }

    private fun findHighestQualityProfiles(): EncoderProfilesProxy? {
        for (quality in QUALITY_HIGH_TO_LOW) {
            val profiles = getAll(quality)
            if (profiles != null) {
                return profiles
            }
        }
        return null
    }

    private fun findLowestQualityProfiles(): EncoderProfilesProxy? {
        for (index in QUALITY_HIGH_TO_LOW.lastIndex downTo 0) {
            val profiles = getAll(QUALITY_HIGH_TO_LOW[index])
            if (profiles != null) {
                return profiles
            }
        }
        return null
    }

    @Nullable
    private fun getProfilesInternal(quality: Int): EncoderProfilesProxy? {
        if (Build.VERSION.SDK_INT >= 31) {
            val profiles: EncoderProfiles = Api31Impl.getAll(cameraIdString, quality) ?: return null

            val isVideoProfilesInvalid = DeviceQuirks[InvalidVideoProfilesQuirk::class.java] != null
            if (isVideoProfilesInvalid) {
                Logger.d(
                    TAG,
                    "EncoderProfiles contains invalid video profiles, use " +
                        "CamcorderProfile to create EncoderProfilesProxy.",
                )
            } else {
                try {
                    return EncoderProfilesProxyCompat.from(profiles)
                } catch (_: NullPointerException) {
                    Logger.d(
                        TAG,
                        "Unable to create EncoderProfilesProxy. Fall back to CamcorderProfile.",
                    )
                }
            }
        }

        return createProfilesFromCamcorderProfile(quality)
    }

    @Nullable
    @Suppress("DEPRECATION")
    private fun createProfilesFromCamcorderProfile(quality: Int): EncoderProfilesProxy? {
        var profile: CamcorderProfile? = null
        try {
            profile = CamcorderProfile.get(cameraId, quality)
        } catch (e: RuntimeException) {
            // CamcorderProfile.get() will throw
            // - RuntimeException if not able to retrieve camcorder profile params.
            // - IllegalArgumentException if quality is not valid.
            Logger.w(TAG, "Unable to get CamcorderProfile by quality: $quality", e)
        }
        return if (profile != null) EncoderProfilesProxyCompat.from(profile) else null
    }

    private fun isEncoderProfilesResolutionValidInQuirk(
        quality: Int,
        profiles: EncoderProfilesProxy,
    ): Boolean {
        val camcorderProfileResolutionQuirk =
            cameraQuirks[CamcorderProfileResolutionQuirk::class.java] ?: return true
        if (!camcorderProfileResolutionQuirk.requiresValidation(quality)) {
            return true
        }
        val videoProfiles = profiles.videoProfiles
        if (videoProfiles.isEmpty()) {
            // Empty video profiles is valid according to the doc.
            return true
        }
        // cts/CamcorderProfileTest.java ensures all video profiles have the same size so we just
        // need to check the first video profile.
        val videoProfile = videoProfiles[0]
        return camcorderProfileResolutionQuirk.isProfileResolutionValid(
            quality,
            videoProfile.resolution,
        )
    }

    @RequiresApi(31)
    internal object Api31Impl {
        fun getAll(cameraId: String, quality: Int): EncoderProfiles? {
            return CamcorderProfile.getAll(cameraId, quality)
        }
    }

    public companion object {
        private const val TAG = "EncoderProfilesProviderAdapter"
    }
}
