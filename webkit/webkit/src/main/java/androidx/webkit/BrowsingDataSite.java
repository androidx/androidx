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

package androidx.webkit;

import android.webkit.WebStorage;

import androidx.annotation.IntRange;
import androidx.annotation.RestrictTo;

import org.jspecify.annotations.NonNull;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Snapshot of a site that has stored browsing data in a {@link WebStorage} instance, as returned
 * by {@link WebStorageCompat#getBrowsingDataSites(WebStorage, Executor,
 * java.util.function.Consumer)} and
 * {@link WebStorageCompat#getBrowsingDataSites(WebStorage, java.util.function.Consumer)}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class BrowsingDataSite {
    private final @NonNull String mSite;
    private final long mStorageSizeBytes;

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public BrowsingDataSite(@NonNull String site, @IntRange(from = 0) long storageSizeBytes) {
        mSite = Objects.requireNonNull(site, "site must not be null");
        mStorageSizeBytes = storageSizeBytes;
    }

    /**
     * Returns the site identifier associated with the stored browsing data, typically the
     * registrable domain (eTLD+1, such as {@code "example.com"}), or the host when no
     * registrable domain applies (for example, an IP address or {@code "localhost"}).
     *
     * <p>The returned value is suitable for passing directly to
     * {@link DeleteBrowsingDataOptions.Builder#setIncludedSites(Set)},
     * {@link DeleteBrowsingDataOptions.Builder#setExcludedSites(Set)}, and
     * {@link WebStorageCompat#deleteBrowsingDataForSite(WebStorage, String, Executor, Runnable)}.
     */
    public @NonNull String getSite() {
        return mSite;
    }

    /**
     * Returns the approximate on-disk size, in bytes, of site data stored for this site at
     * the time this snapshot was captured.
     *
     * <p>This accounts for web-facing site storage (such as local storage and IndexedDB)
     * and excludes non-site storage such as the HTTP cache. May be {@code 0} if the stored
     * data (for example, cookies) does not report a disk footprint or occupies negligible
     * space.
     */
    @IntRange(from = 0)
    public long getStorageSizeBytes() {
        return mStorageSizeBytes;
    }
}
