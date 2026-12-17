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

import androidx.annotation.IntDef;
import androidx.annotation.RestrictTo;
import androidx.appsearch.annotation.SdkExtensionApi;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.flags.FlaggedApi;
import androidx.appsearch.flags.Flags;
import androidx.appsearch.safeparcel.AbstractSafeParcelable;
import androidx.appsearch.safeparcel.SafeParcelable;
import androidx.appsearch.safeparcel.stub.StubCreators.CompletenessRecordCreator;
import androidx.appsearch.safeparcel.stub.StubCreators.DocumentChangeResponseCreator;
import androidx.core.util.ObjectsCompat;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Collections;
import java.util.List;

/**
 * <!--@exportToFramework:ifJetpack()-->
 * The response of
 * {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync}, describing
 * the documents that changed after a given point in time.
 *
 * <p>Results are paginated. If {@link #hasMoreChanges} is {@code true}, call
 * {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync} again with
 * {@link #getNextPaginationToken} to retrieve the next page of changes. The
 * {@link #getNextPaginationToken} is always populated, and can be saved by the caller to later
 * retrieve changes that occur after this call.
 * <!--@exportToFramework:else()
 * The response
 * {@if (surface("hidden")) {
 *     of {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync},
 * } else {
 *     to an offline observer document-change query,
 * }}
 * describing the documents that changed after a given point in time.
 *
 * <p>Results are paginated. If {@link #hasMoreChanges} is {@code true},
 * {@if (surface("hidden")) {
 *     call {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync}
 *     again
 * } else {
 *     query for document changes again
 * }}
 * with {@link #getNextPaginationToken} to retrieve the next page of changes. The
 * {@link #getNextPaginationToken} is always populated, and can be saved by the caller to later
 * retrieve changes that occur after this call.
 * -->
 *
 * <p>Retrieving changes is idempotent: retrieving changes again with the same arguments returns
 * the same changes, plus any that have happened since. Callers should therefore be prepared to
 * process the same change more than once.
 */
// TODO(b/568469783): unhide the API once offline observers are ready.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@FlaggedApi(Flags.FLAG_ENABLE_OFFLINE_OBSERVERS)
@ExperimentalAppSearchApi
@SafeParcelable.Class(creator = "DocumentChangeResponseCreator")
@SuppressWarnings("HiddenSuperclass")
@SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
public final class DocumentChangeResponse implements SafeParcelable {
    /** Creator class for {@link DocumentChangeResponse}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final Parcelable.@NonNull Creator<DocumentChangeResponse> CREATOR =
            new DocumentChangeResponseCreator();

    @AbstractSafeParcelable.Field(id = 1, getter = "getDocumentChangeRecords")
    private final List<DocumentChangeRecord> mDocumentChangeRecords;
    @AbstractSafeParcelable.Field(id = 2, getter = "hasMoreChanges")
    private final boolean mHasMoreChanges;
    @AbstractSafeParcelable.Field(id = 3, getter = "getNextPaginationToken")
    private final OfflineObserverPaginationToken mNextPaginationToken;
    @AbstractSafeParcelable.Field(id = 4, getter = "getCompletenessRecord")
    private final CompletenessRecord mCompletenessRecord;

    /**
     * Constructs a new {@link DocumentChangeResponse}.
     *
     * @param documentChangeRecords The records of changed documents, grouped by package,
     *                              database, namespace and schema type.
     * @param hasMoreChanges        Whether there are more changes available to retrieve.
     * @param nextPaginationToken   The token to pass to the next call to retrieve the next page
     *                              of changes.
     * @param completenessRecord    Whether all changes in the requested time range are returned.
     */
    @AbstractSafeParcelable.Constructor
    public DocumentChangeResponse(
            @AbstractSafeParcelable.Param(id = 1)
                    @NonNull List<DocumentChangeRecord> documentChangeRecords,
            @AbstractSafeParcelable.Param(id = 2) boolean hasMoreChanges,
            @AbstractSafeParcelable.Param(id = 3)
                    @NonNull OfflineObserverPaginationToken nextPaginationToken,
            @AbstractSafeParcelable.Param(id = 4)
                    @NonNull CompletenessRecord completenessRecord) {
        mDocumentChangeRecords = Collections.unmodifiableList(
                Preconditions.checkNotNull(documentChangeRecords));
        mHasMoreChanges = hasMoreChanges;
        mNextPaginationToken = Preconditions.checkNotNull(nextPaginationToken);
        mCompletenessRecord = Preconditions.checkNotNull(completenessRecord);
    }

    /**
     * Returns the records of changed documents, grouped by package, database, namespace and
     * schema type.
     *
     * <p>This may be empty if there are no changes.
     */
    public @NonNull List<DocumentChangeRecord> getDocumentChangeRecords() {
        return mDocumentChangeRecords;
    }

    /**
     * Returns whether there are more changes available.
     *
     * <p>If {@code true}, use {@link #getNextPaginationToken} to retrieve the next page of
     * changes.
     */
    public boolean hasMoreChanges() {
        return mHasMoreChanges;
    }

    /**
     * <!--@exportToFramework:ifJetpack()-->
     * Returns the token to pass to the next call of
     * {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync} to
     * retrieve the next page of changes, or changes that happen after this call.
     * <!--@exportToFramework:else()
     * Returns the token to pass to the next
     * {@if (surface("hidden")) {
     *     call of
     *     {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync}
     * } else {
     *     document-change query
     * }}
     * to retrieve the next page of changes, or changes that happen after this call.
     * -->
     */
    public @NonNull OfflineObserverPaginationToken getNextPaginationToken() {
        return mNextPaginationToken;
    }

    /**
     * Returns whether all changes in the requested time range are returned, and if not, from when
     * deletions may be missing.
     */
    public @NonNull CompletenessRecord getCompletenessRecord() {
        return mCompletenessRecord;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DocumentChangeResponse)) {
            return false;
        }
        DocumentChangeResponse that = (DocumentChangeResponse) o;
        return mHasMoreChanges == that.mHasMoreChanges
                && mDocumentChangeRecords.equals(that.mDocumentChangeRecords)
                && mNextPaginationToken.equals(that.mNextPaginationToken)
                && mCompletenessRecord.equals(that.mCompletenessRecord);
    }

    @Override
    public int hashCode() {
        return ObjectsCompat.hash(mDocumentChangeRecords, mHasMoreChanges, mNextPaginationToken,
                mCompletenessRecord);
    }

    @Override
    public @NonNull String toString() {
        return "DocumentChangeResponse{"
                + "documentChangeRecords=" + mDocumentChangeRecords
                + ", hasMoreChanges=" + mHasMoreChanges
                + ", nextPaginationToken=" + mNextPaginationToken
                + ", completenessRecord=" + mCompletenessRecord
                + '}';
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
        DocumentChangeResponseCreator.writeToParcel(this, dest, flags);
    }

    /**
     * Describes whether a {@link DocumentChangeResponse} contains every change in the requested
     * time range.
     *
     * <p>Deletions can be missing if, for example, they were purged after their time to live or
     * lost to data loss. If {@link #getCompletionStatus} is
     * {@link #COMPLETENESS_RECORD_DELETIONS_INCOMPLETE}, the caller may have missed deletions of
     * documents it has seen, and should resync, e.g. by looking up every document it knows about.
     *
     * <p>The same record may be returned on later calls, but its missing deletions only need to be
     * handled once. Callers can remember the last {@link #getDeletionCutoffTimestampMillis} they
     * handled and ignore it until a different one is returned.
     */
    @SafeParcelable.Class(creator = "CompletenessRecordCreator")
    @SuppressWarnings("HiddenSuperclass")
    public static final class CompletenessRecord implements SafeParcelable {
        /** Creator class for {@link CompletenessRecord}. */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public static final Parcelable.@NonNull Creator<CompletenessRecord> CREATOR =
                new CompletenessRecordCreator();

        /** All changes in the requested time range are returned. */
        public static final int COMPLETENESS_RECORD_COMPLETE = 0;

        /**
         * All additions and updates in the requested time range are returned,
         * but some deletions in the requested time range may be missing.
         * Deletions at or before {@link #getDeletionCutoffTimestampMillis} may
         * be missing; deletions after it are all returned.
         */
        public static final int COMPLETENESS_RECORD_DELETIONS_INCOMPLETE = 1;

        /** Completion status of the changes in a {@link DocumentChangeResponse}. */
        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @IntDef(value = {
                COMPLETENESS_RECORD_COMPLETE,
                COMPLETENESS_RECORD_DELETIONS_INCOMPLETE,
        })
        @Retention(RetentionPolicy.SOURCE)
        public @interface CompletionStatus {
        }

        @AbstractSafeParcelable.Field(id = 1, getter = "getCompletionStatus")
        private final @CompletionStatus int mCompletionStatus;
        @AbstractSafeParcelable.Field(id = 2, getter = "getDeletionCutoffTimestampMillis")
        private final long mDeletionCutoffTimestampMillis;

        /**
         * Constructs a new {@link CompletenessRecord}.
         *
         * @param completionStatus              Whether all changes in the requested time range
         *                                      are returned.
         * @param deletionCutoffTimestampMillis The timestamp, in milliseconds since epoch, at or
         *                                      before which deletions may be missing. Must be 0
         *                                      if {@code completionStatus} is
         *                                      {@link #COMPLETENESS_RECORD_COMPLETE}.
         */
        @AbstractSafeParcelable.Constructor
        public CompletenessRecord(
                @AbstractSafeParcelable.Param(id = 1) @CompletionStatus int completionStatus,
                @AbstractSafeParcelable.Param(id = 2) long deletionCutoffTimestampMillis) {
            Preconditions.checkArgumentInRange(completionStatus, COMPLETENESS_RECORD_COMPLETE,
                    COMPLETENESS_RECORD_DELETIONS_INCOMPLETE, "completionStatus");
            Preconditions.checkArgument(
                    completionStatus != COMPLETENESS_RECORD_COMPLETE
                            || deletionCutoffTimestampMillis == 0,
                    "deletionCutoffTimestampMillis must be 0 when completionStatus is "
                            + "COMPLETENESS_RECORD_COMPLETE");
            mCompletionStatus = completionStatus;
            mDeletionCutoffTimestampMillis = deletionCutoffTimestampMillis;
        }

        /**
         * Returns whether all changes in the requested time range can be retrieved through the
         * DocumentChangeResponse and subsequent calls to getDocumentChanges if
         * DocumentChangeResponse.hasMoreChanges is true.
         */
        public @CompletionStatus int getCompletionStatus() {
            return mCompletionStatus;
        }

        /**
         * Returns the timestamp, in milliseconds since epoch, at or before which deletions may be
         * missing, if {@link #getCompletionStatus} is
         * {@link #COMPLETENESS_RECORD_DELETIONS_INCOMPLETE}. Deletions after this timestamp are all
         * returned.
         *
         * <p>Returns 0 if {@link #getCompletionStatus} is {@link #COMPLETENESS_RECORD_COMPLETE}.
         */
        public long getDeletionCutoffTimestampMillis() {
            return mDeletionCutoffTimestampMillis;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof CompletenessRecord)) {
                return false;
            }
            CompletenessRecord that = (CompletenessRecord) o;
            return mCompletionStatus == that.mCompletionStatus
                    && mDeletionCutoffTimestampMillis == that.mDeletionCutoffTimestampMillis;
        }

        @Override
        public int hashCode() {
            return ObjectsCompat.hash(mCompletionStatus, mDeletionCutoffTimestampMillis);
        }

        @Override
        public @NonNull String toString() {
            return "CompletenessRecord{"
                    + "completionStatus=" + mCompletionStatus
                    + ", deletionCutoffTimestampMillis=" + mDeletionCutoffTimestampMillis
                    + '}';
        }

        /**
         * Always returns 0 because this class does not contain file descriptors.
         *
         * <p>Defined here instead of inheriting it from {@code AbstractSafeParcelable}, whose
         * final {@code describeContents()} carries an unrelated, already finalized API flag.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @Override
        public int describeContents() {
            return 0;
        }

        /** Writes this object to the given {@link Parcel}. */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            CompletenessRecordCreator.writeToParcel(this, dest, flags);
        }
    }
}
