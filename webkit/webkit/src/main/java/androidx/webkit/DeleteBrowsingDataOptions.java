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

import org.chromium.support_lib_boundary.WebStorageBoundaryInterface.DeleteBrowsingDataOptionsField;
import org.jspecify.annotations.NonNull;

import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;

/**
 * Configuration options for selective browsing data deletion via
 * {@link WebStorageCompat#deleteBrowsingData(WebStorage, DeleteBrowsingDataOptions, Executor,
 * Runnable)} and
 * {@link WebStorageCompat#deleteBrowsingData(WebStorage, DeleteBrowsingDataOptions, Runnable)}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class DeleteBrowsingDataOptions {

    /**
     * Sentinel timestamp representing the beginning of time for
     * {@link Builder#setTimeRange(long, long)}.
     */
    public static final long TIME_MIN_MILLIS = 0L;

    /**
     * Sentinel timestamp representing the end of time for
     * {@link Builder#setTimeRange(long, long)}.
     */
    public static final long TIME_MAX_MILLIS = Long.MAX_VALUE;

    private final @NonNull Set<@NonNull String> mIncludedSites;
    private final @NonNull Set<@NonNull String> mExcludedSites;
    private final long mStartTimeMillis;
    private final long mEndTimeMillis;

    private DeleteBrowsingDataOptions(
            @NonNull Set<@NonNull String> includedSites,
            @NonNull Set<@NonNull String> excludedSites,
            long startTimeMillis,
            long endTimeMillis) {
        mIncludedSites = includedSites;
        mExcludedSites = excludedSites;
        mStartTimeMillis = startTimeMillis;
        mEndTimeMillis = endTimeMillis;
    }

    /**
     * Returns the immutable set of sites to include in deletion, or an empty set if not
     * restricted to specific included sites.
     *
     * <p>The returned set contains the exact strings supplied to
     * {@link Builder#setIncludedSites(Set)}, without normalization. Normalization to the
     * registrable domain (eTLD+1) occurs when deletion runs.
     */
    public @NonNull Set<@NonNull String> getIncludedSites() {
        return mIncludedSites;
    }

    /**
     * Returns the immutable set of sites to exclude from deletion, or an empty set if no sites
     * are excluded.
     *
     * <p>The returned set contains the exact strings supplied to
     * {@link Builder#setExcludedSites(Set)}, without normalization. Normalization to the
     * registrable domain (eTLD+1) occurs when deletion runs.
     */
    public @NonNull Set<@NonNull String> getExcludedSites() {
        return mExcludedSites;
    }

    /**
     * Returns the start of the time range for deletion, in milliseconds since the Unix epoch
     * (UTC). Defaults to {@link #TIME_MIN_MILLIS}.
     */
    @IntRange(from = 0)
    public long getStartTimeMillis() {
        return mStartTimeMillis;
    }

    /**
     * Returns the end of the time range for deletion, in milliseconds since the Unix epoch
     * (UTC). Defaults to {@link #TIME_MAX_MILLIS}.
     */
    @IntRange(from = 0)
    public long getEndTimeMillis() {
        return mEndTimeMillis;
    }

    /**
     * Serializes the {@link DeleteBrowsingDataOptions} to a {@link BiConsumer} for use with the
     * support library glue layer.
     *
     * <p>This method is for internal library use only.
     *
     * @param chromiumConfig The {@link BiConsumer} to serialize the options to.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public void accept(
            @NonNull BiConsumer<@DeleteBrowsingDataOptionsField Integer, Object> chromiumConfig) {
        if (!mIncludedSites.isEmpty()) {
            chromiumConfig.accept(DeleteBrowsingDataOptionsField.INCLUDED_SITES, mIncludedSites);
        }
        if (!mExcludedSites.isEmpty()) {
            chromiumConfig.accept(DeleteBrowsingDataOptionsField.EXCLUDED_SITES, mExcludedSites);
        }
        if (mStartTimeMillis != TIME_MIN_MILLIS) {
            chromiumConfig.accept(
                    DeleteBrowsingDataOptionsField.START_TIME_MILLIS, mStartTimeMillis);
        }
        if (mEndTimeMillis != TIME_MAX_MILLIS) {
            chromiumConfig.accept(DeleteBrowsingDataOptionsField.END_TIME_MILLIS, mEndTimeMillis);
        }
    }

    /**
     * Builder for {@link DeleteBrowsingDataOptions}.
     */
    public static final class Builder {
        private @NonNull Set<@NonNull String> mIncludedSites = Collections.emptySet();
        private @NonNull Set<@NonNull String> mExcludedSites = Collections.emptySet();
        private long mStartTimeMillis = TIME_MIN_MILLIS;
        private long mEndTimeMillis = TIME_MAX_MILLIS;

        /**
         * Creates a new {@link Builder} with default options (delete all sites across all time).
         */
        public Builder() {}

        /**
         * Restricts deletion to only the specified sites. Mutually exclusive with
         * {@link #setExcludedSites(Set)}.
         *
         * <p>Each entry may be a domain name (for example, {@code "example.com"} or
         * {@code "sub.example.com"}), an IP address, {@code "localhost"}, or a full URL (for
         * example, {@code "https://example.com/path"}), matching the input format accepted by
         * {@link WebStorageCompat#deleteBrowsingDataForSite(WebStorage, String, Executor,
         * Runnable)}.
         *
         * <p>Inputs are parsed and normalized to their registrable domain (eTLD+1) when deletion
         * runs, rather than in this setter or {@link #build()}. Because cookies are scoped to the
         * site rather than the origin, specifying any subdomain (for example,
         * {@code "mail.example.com"}) normalizes to {@code "example.com"} and deletes browsing
         * data across all subdomains of {@code "example.com"} (such as
         * {@code "docs.example.com"}). Unparsable inputs cause an
         * {@link IllegalArgumentException} when {@code deleteBrowsingData} is invoked.
         *
         * @param sites The non-empty set of sites whose browsing data should be deleted.
         * @return This {@link Builder} instance for method chaining.
         * @throws IllegalArgumentException if {@code sites} is empty.
         */
        public @NonNull Builder setIncludedSites(@NonNull Set<@NonNull String> sites) {
            Objects.requireNonNull(sites, "sites must not be null");
            if (sites.isEmpty()) {
                throw new IllegalArgumentException("sites must not be empty");
            }
            mIncludedSites = Collections.unmodifiableSet(new HashSet<>(sites));
            return this;
        }

        /**
         * Deletes browsing data for all sites except the specified sites. Mutually exclusive with
         * {@link #setIncludedSites(Set)}.
         *
         * <p>Each entry may be a domain name (for example, {@code "example.com"} or
         * {@code "sub.example.com"}), an IP address, {@code "localhost"}, or a full URL (for
         * example, {@code "https://example.com/path"}), matching the input format accepted by
         * {@link WebStorageCompat#deleteBrowsingDataForSite(WebStorage, String, Executor,
         * Runnable)}.
         *
         * <p>Inputs are parsed and normalized to their registrable domain (eTLD+1) when deletion
         * runs, rather than in this setter or {@link #build()}. Because cookies are scoped to the
         * site rather than the origin, specifying any subdomain (for example,
         * {@code "mail.example.com"}) normalizes to {@code "example.com"} and preserves browsing
         * data across all subdomains of {@code "example.com"} (such as
         * {@code "docs.example.com"}). Unparsable inputs cause an
         * {@link IllegalArgumentException} when {@code deleteBrowsingData} is invoked.
         *
         * @param sites The non-empty set of sites whose browsing data should be preserved.
         * @return This {@link Builder} instance for method chaining.
         * @throws IllegalArgumentException if {@code sites} is empty.
         */
        public @NonNull Builder setExcludedSites(@NonNull Set<@NonNull String> sites) {
            Objects.requireNonNull(sites, "sites must not be null");
            if (sites.isEmpty()) {
                throw new IllegalArgumentException("sites must not be empty");
            }
            mExcludedSites = Collections.unmodifiableSet(new HashSet<>(sites));
            return this;
        }

        /**
         * Restricts deletion to browsing data created within {@code [startTimeMillis,
         * endTimeMillis]}, expressed in milliseconds since the Unix epoch (UTC) (for example,
         * {@link System#currentTimeMillis()}).
         *
         * <p>Pass {@link #TIME_MAX_MILLIS} for {@code endTimeMillis} to delete everything from
         * {@code startTimeMillis} onwards. {@link #TIME_MIN_MILLIS} represents the beginning of
         * time.
         *
         * @param startTimeMillis Start of the deletion range in milliseconds since Unix epoch.
         * @param endTimeMillis End of the deletion range in milliseconds since Unix epoch.
         * @return This {@link Builder} instance for method chaining.
         * @throws IllegalArgumentException if {@code startTimeMillis < 0} or
         *     {@code endTimeMillis <= startTimeMillis}.
         */
        // Corresponding getters are getStartTimeMillis() and getEndTimeMillis().
        @SuppressWarnings("MissingGetterMatchingBuilder")
        public @NonNull Builder setTimeRange(
                @IntRange(from = 0) long startTimeMillis,
                @IntRange(from = 0) long endTimeMillis) {
            if (startTimeMillis < 0) {
                throw new IllegalArgumentException("startTimeMillis must be >= 0");
            }
            if (endTimeMillis <= startTimeMillis) {
                throw new IllegalArgumentException("endTimeMillis must be > startTimeMillis");
            }
            mStartTimeMillis = startTimeMillis;
            mEndTimeMillis = endTimeMillis;
            return this;
        }

        /**
         * Builds a new immutable {@link DeleteBrowsingDataOptions} instance.
         *
         * @return The constructed {@link DeleteBrowsingDataOptions}.
         * @throws IllegalStateException if both included and excluded sites are non-empty.
         */
        public @NonNull DeleteBrowsingDataOptions build() {
            if (!mIncludedSites.isEmpty() && !mExcludedSites.isEmpty()) {
                throw new IllegalStateException(
                        "Cannot specify both included and excluded sites.");
            }
            return new DeleteBrowsingDataOptions(
                    mIncludedSites, mExcludedSites, mStartTimeMillis, mEndTimeMillis);
        }
    }
}
