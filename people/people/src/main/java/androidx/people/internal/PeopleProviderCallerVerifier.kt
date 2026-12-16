/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.people.internal

import android.content.Context
import androidx.annotation.RestrictTo

/**
 * Recognizes a People Provider that `androidx.people:people` cannot recognize by itself, so that
 * `androidx.people.PeopleDirectoryContentProvider` accepts its queries.
 *
 * Implemented by `androidx.people:people-play-services`, which this artifact loads by name.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface PeopleProviderCallerVerifier {

    /** Returns whether [uid] belongs to this People Provider. */
    public fun isPeopleProvider(context: Context, uid: Int): Boolean
}

/** The only class name this artifact knows from `androidx.people:people-play-services`. */
private const val PLAY_SERVICES_CALLER_VERIFIER =
    "androidx.people.playservices.PlayServicesCallerVerifier"

/**
 * The verifier for the Google Play services People Provider, or `null` when
 * `androidx.people:people-play-services` is not part of the application. Tests may replace it.
 */
@Volatile
internal var playServicesCallerVerifier: PeopleProviderCallerVerifier? =
    loadByName(PLAY_SERVICES_CALLER_VERIFIER, PeopleProviderCallerVerifier::class.java)
