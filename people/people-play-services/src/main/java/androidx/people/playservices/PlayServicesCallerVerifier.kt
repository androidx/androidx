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

package androidx.people.playservices

import android.content.Context
import androidx.annotation.RestrictTo
import androidx.people.internal.PeopleProviderCallerVerifier
import com.google.android.gms.common.util.UidVerifier

/**
 * Recognizes the Google Play services People Provider, so that `PeopleDirectoryContentProvider`
 * accepts its queries. `androidx.people:people` loads this class by name when this artifact is part
 * of the application.
 *
 * Do not reference this class directly.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class PlayServicesCallerVerifier : PeopleProviderCallerVerifier {

    override fun isPeopleProvider(context: Context, uid: Int): Boolean =
        UidVerifier.isGooglePlayServicesUid(context, uid)
}
