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
import androidx.collection.IntSet
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.runtime.Stable

private val AndroidXRemoteProfile: RemoteProfile = RemoteProfile(RcPlatformProfiles.ANDROIDX)

/** The default AndroidX [RemoteProfile] supporting standard AndroidX RemoteCompose operations. */
@Stable
public val RemoteProfile.Companion.AndroidX: RemoteProfile
    get() = AndroidXRemoteProfile

/**
 * Creates a [RemoteProfile] configured for Android RemoteCompose creation.
 *
 * This factory is intended for host integrators (such as Glance Wear) that define custom capability
 * profiles for a specific target host. Most callers should use [RemoteProfile.AndroidX] or a
 * host-provided profile.
 *
 * @param apiLevel The document API level supported by this profile. Defaults to the latest document
 *   API level.
 * @param profileFlags The operation profile bitmask specifying the profile category. Defaults to
 *   the AndroidX profile flags.
 * @param supportedOperations An optional explicit set of supported operation IDs. If specified,
 *   only operations in this set will be enabled in the document buffer. If `null`, all operations
 *   defined by [apiLevel] and [profileFlags] are used.
 * @return A [RemoteProfile] configured for Android RemoteCompose creation.
 */
public fun RemoteProfile(
    @IntRange(from = 1) apiLevel: Int = CoreDocument.DOCUMENT_API_LEVEL,
    profileFlags: Int = RcProfiles.PROFILE_ANDROIDX,
    supportedOperations: IntSet? = null,
): RemoteProfile {
    require(apiLevel >= 1) { "apiLevel must be >= 1, was $apiLevel" }
    return RemoteProfile(
        Profile(
            docApiLevel = apiLevel,
            profileFlags = profileFlags,
            supportedOperations = supportedOperations,
        )
    )
}
