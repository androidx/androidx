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

package androidx.appsearch.observer;

import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;

import androidx.annotation.RestrictTo;
import androidx.appsearch.annotation.HideInPlatform;
import androidx.appsearch.annotation.SdkExtensionApi;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.flags.FlaggedApi;
import androidx.appsearch.flags.Flags;
import androidx.appsearch.safeparcel.AbstractSafeParcelable;
import androidx.appsearch.safeparcel.SafeParcelable;
import androidx.appsearch.safeparcel.stub.StubCreators.OfflineObserverPaginationTokenCreator;
import androidx.core.util.ObjectsCompat;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * <!--@exportToFramework:ifJetpack()-->
 * An opaque token used to retrieve a page of document changes from
 * {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync}.
 * <!--@exportToFramework:else()
 * An opaque token used to retrieve a page of document changes
 * {@if (surface("hidden")) {
 *     from {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync}.
 * } else {
 *     from AppSearch.
 * }}
 * -->
 *
 * <p>To start retrieving changes, construct an {@link OfflineObserverPaginationToken} with the
 * time from which changes are wanted. To continue retrieving changes, pass the
 * {@link DocumentChangeResponse#getNextPaginationToken} of the previous response.
 */
// TODO(b/568469783): unhide the API once offline observers are ready.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@FlaggedApi(Flags.FLAG_ENABLE_OFFLINE_OBSERVERS)
@ExperimentalAppSearchApi
@SafeParcelable.Class(creator = "OfflineObserverPaginationTokenCreator")
@SuppressWarnings("HiddenSuperclass")
@SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
public final class OfflineObserverPaginationToken implements SafeParcelable {
    /** Creator class for {@link OfflineObserverPaginationToken}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final Parcelable.@NonNull Creator<OfflineObserverPaginationToken> CREATOR =
            new OfflineObserverPaginationTokenCreator();

    @AbstractSafeParcelable.Field(id = 1, getter = "getLastSyncTimestampMillis")
    private final long mLastSyncTimestampMillis;

    /**
     * Constructs a new {@link OfflineObserverPaginationToken}.
     *
     * @param lastSyncTimestampMillis Changes that occurred after this time, in milliseconds since
     *                                epoch, will be returned.
     */
    @AbstractSafeParcelable.Constructor
    public OfflineObserverPaginationToken(
            @AbstractSafeParcelable.Param(id = 1) long lastSyncTimestampMillis) {
        mLastSyncTimestampMillis = lastSyncTimestampMillis;
    }

    /** Returns the time, in milliseconds since epoch, after which changes will be returned. */
    @HideInPlatform
    public long getLastSyncTimestampMillis() {
        return mLastSyncTimestampMillis;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof OfflineObserverPaginationToken)) {
            return false;
        }
        OfflineObserverPaginationToken that = (OfflineObserverPaginationToken) o;
        return mLastSyncTimestampMillis == that.mLastSyncTimestampMillis;
    }

    @Override
    public int hashCode() {
        return ObjectsCompat.hash(mLastSyncTimestampMillis);
    }

    @Override
    public @NonNull String toString() {
        return "OfflineObserverPaginationToken{lastSyncTimestampMillis="
                + mLastSyncTimestampMillis + '}';
    }

    /**
     * Always returns 0 because this class does not contain file descriptors.
     *
     * <p>Defined here instead of inheriting it from {@code AbstractSafeParcelable}, whose final
     * {@code describeContents()} carries an unrelated, already finalized API flag.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @Override
    public int describeContents() {
        return 0;
    }

    /** Writes this object to the given {@link Parcel}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        OfflineObserverPaginationTokenCreator.writeToParcel(this, dest, flags);
    }
}
