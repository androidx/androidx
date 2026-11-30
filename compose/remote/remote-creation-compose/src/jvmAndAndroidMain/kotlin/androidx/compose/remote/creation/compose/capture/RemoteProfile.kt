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

@file:JvmName("RemoteProfileKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.capture

import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.runtime.Immutable

/**
 * Describes the capabilities and target format of a RemoteCompose host when capturing a document.
 *
 * A [RemoteProfile] determines the document API level and the set of RemoteCompose operations
 * supported by the target host. Use `RemoteProfile.AndroidX` for the default AndroidX profile, or
 * construct a custom profile when targeting a host with specific capabilities.
 *
 * @property apiLevel The RemoteCompose document API level supported by this profile.
 */
@Immutable
public class RemoteProfile internal constructor(internal val coreProfile: Profile) {

    /**
     * The RemoteCompose document format API level supported by this profile (for example, `6` or
     * `7`), not the Android SDK API level.
     */
    @get:IntRange(from = 1)
    public val apiLevel: Int
        get() = coreProfile.apiLevel

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteProfile) return false
        return coreProfile.apiLevel == other.coreProfile.apiLevel &&
            coreProfile.operationsProfiles == other.coreProfile.operationsProfiles &&
            coreProfile.supportedOperations == other.coreProfile.supportedOperations
    }

    override fun hashCode(): Int {
        var result = coreProfile.apiLevel
        result = 31 * result + coreProfile.operationsProfiles
        result = 31 * result + coreProfile.supportedOperations.hashCode()
        return result
    }

    override fun toString(): String = "RemoteProfile(apiLevel=$apiLevel)"

    public companion object
}

/** Wraps this internal [Profile] as a [RemoteProfile]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun Profile.toRemoteProfile(): RemoteProfile = RemoteProfile(this)

/** Unwraps this [RemoteProfile] to its underlying internal [Profile]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteProfile.toCoreProfile(): Profile = coreProfile
