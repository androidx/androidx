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
import androidx.appsearch.annotation.SdkExtensionApi;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.flags.FlaggedApi;
import androidx.appsearch.flags.Flags;
import androidx.appsearch.safeparcel.AbstractSafeParcelable;
import androidx.appsearch.safeparcel.SafeParcelable;
import androidx.appsearch.safeparcel.stub.StubCreators.DocumentChangeRecordCreator;
import androidx.core.util.ObjectsCompat;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Describes documents that changed for a given package, database, namespace and schema type, and
 * when each of those documents changed.
 *
 * <p>This is the offline counterpart of the {@link DocumentChangeInfo} delivered to
 * {@link ObserverCallback#onDocumentChanged}. {@link #getChanges} returns a
 * {@link DocumentChangeInfo} describing which documents changed, and
 * {@link #getOperationTimestampsMillis} returns the time at which each of those documents changed,
 * keyed by document ID.
 *
 * <p>Document IDs are returned in chronological order of their operation timestamps, from oldest
 * to newest. This applies both to the iteration order of {@link #getOperationTimestampsMillis}
 * and to {@link DocumentChangeInfo#getChangedDocumentIds} of {@link #getChanges}, so callers can
 * process the changed documents in the order they changed.
 *
 * <p>A {@link DocumentChangeRecord} does not convey what kind of change occurred (a document was
 * added, updated or removed), nor the old or new values of the document. It is up to the caller
 * to use the returned document IDs to look up what has changed.
 *
 * <!--@exportToFramework:ifJetpack()-->
 * @see androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync
 * <!--@exportToFramework:else()
 * @if (surface("hidden")) {
 *     :@see androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync
 * }
 * -->
 */
// TODO(b/568469783): unhide the API once offline observers are ready.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@FlaggedApi(Flags.FLAG_ENABLE_OFFLINE_OBSERVERS)
@ExperimentalAppSearchApi
@SafeParcelable.Class(creator = "DocumentChangeRecordCreator")
@SuppressWarnings("HiddenSuperclass")
@SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
public final class DocumentChangeRecord implements SafeParcelable {
    /** Creator class for {@link DocumentChangeRecord}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final Parcelable.@NonNull Creator<DocumentChangeRecord> CREATOR =
            new DocumentChangeRecordCreator();

    // The following fields only exist to be parcelled, since neither DocumentChangeInfo nor Map
    // can be parcelled. mChanges and mOperationTimestampsMillis are rebuilt from them in the
    // constructor. The document at index i of mDocumentIds changed at index i of mTimestamps.

    @AbstractSafeParcelable.Field(id = 1, getter = "getPackageNameForParcel")
    private final String mPackageName;
    @AbstractSafeParcelable.Field(id = 2, getter = "getDatabaseNameForParcel")
    private final String mDatabaseName;
    @AbstractSafeParcelable.Field(id = 3, getter = "getNamespaceForParcel")
    private final String mNamespace;
    @AbstractSafeParcelable.Field(id = 4, getter = "getSchemaNameForParcel")
    private final String mSchemaName;
    @AbstractSafeParcelable.Field(id = 5, getter = "getDocumentIdsForParcel")
    private final List<String> mDocumentIds;
    @AbstractSafeParcelable.Field(id = 6, getter = "getTimestampsForParcel")
    private final List<Long> mTimestamps;

    // Not parcelled.
    private final DocumentChangeInfo mChanges;
    private final Map<String, Long> mOperationTimestampsMillis;

    /**
     * Constructs a new {@link DocumentChangeRecord}.
     *
     * @param changes                   The documents that changed.
     * @param operationTimestampsMillis The time, in milliseconds since epoch, at which each
     *                                  document changed, keyed by document ID. Its keys must be
     *                                  equal to {@link DocumentChangeInfo#getChangedDocumentIds}
     *                                  of {@code changes}. Its iteration order is preserved by
     *                                  {@link #getOperationTimestampsMillis}, so it should iterate
     *                                  in chronological order, for example by using a
     *                                  {@link LinkedHashMap}.
     * @throws IllegalArgumentException if the keys of {@code operationTimestampsMillis} are not
     *                                  equal to {@link DocumentChangeInfo#getChangedDocumentIds}
     *                                  of {@code changes}.
     */
    public DocumentChangeRecord(
            @NonNull DocumentChangeInfo changes,
            @NonNull Map<String, Long> operationTimestampsMillis) {
        this(
                Preconditions.checkNotNull(changes).getPackageName(),
                changes.getDatabaseName(),
                changes.getNamespace(),
                changes.getSchemaName(),
                new ArrayList<>(checkKeysMatch(changes, operationTimestampsMillis).keySet()),
                new ArrayList<>(operationTimestampsMillis.values()));
    }

    @AbstractSafeParcelable.Constructor
    DocumentChangeRecord(
            @AbstractSafeParcelable.Param(id = 1) @NonNull String packageName,
            @AbstractSafeParcelable.Param(id = 2) @NonNull String databaseName,
            @AbstractSafeParcelable.Param(id = 3) @NonNull String namespace,
            @AbstractSafeParcelable.Param(id = 4) @NonNull String schemaName,
            @AbstractSafeParcelable.Param(id = 5) @NonNull List<String> documentIds,
            @AbstractSafeParcelable.Param(id = 6) @NonNull List<Long> timestamps) {
        mPackageName = Preconditions.checkNotNull(packageName);
        mDatabaseName = Preconditions.checkNotNull(databaseName);
        mNamespace = Preconditions.checkNotNull(namespace);
        mSchemaName = Preconditions.checkNotNull(schemaName);
        mDocumentIds = Collections.unmodifiableList(new ArrayList<>(documentIds));
        mTimestamps = Collections.unmodifiableList(new ArrayList<>(timestamps));
        if (mDocumentIds.size() != mTimestamps.size()) {
            throw new IllegalArgumentException(
                    "documentIds and timestamps must have the same size, but got "
                            + mDocumentIds.size() + " and " + mTimestamps.size());
        }
        Map<String, Long> operationTimestampsMillis = new LinkedHashMap<>(mDocumentIds.size());
        for (int i = 0; i < mDocumentIds.size(); i++) {
            if (operationTimestampsMillis.put(mDocumentIds.get(i), mTimestamps.get(i)) != null) {
                throw new IllegalArgumentException(
                        "Duplicate document ID: " + mDocumentIds.get(i));
            }
        }
        mOperationTimestampsMillis = Collections.unmodifiableMap(operationTimestampsMillis);
        mChanges = new DocumentChangeInfo(
                mPackageName,
                mDatabaseName,
                mNamespace,
                mSchemaName,
                mOperationTimestampsMillis.keySet());
    }

    private static @NonNull Map<String, Long> checkKeysMatch(
            @NonNull DocumentChangeInfo changes,
            @NonNull Map<String, Long> operationTimestampsMillis) {
        Preconditions.checkNotNull(operationTimestampsMillis);
        if (!operationTimestampsMillis.keySet().equals(changes.getChangedDocumentIds())) {
            throw new IllegalArgumentException(
                    "The keys of operationTimestampsMillis "
                            + operationTimestampsMillis.keySet()
                            + " must be equal to the changed document IDs "
                            + changes.getChangedDocumentIds());
        }
        return operationTimestampsMillis;
    }

    /**
     * Returns the documents that changed.
     *
     * <p>{@link DocumentChangeInfo#getChangedDocumentIds} of the returned object iterates in
     * chronological order of the operation timestamps, from oldest to newest, matching the
     * iteration order of {@link #getOperationTimestampsMillis}.
     */
    public @NonNull DocumentChangeInfo getChanges() {
        return mChanges;
    }

    /**
     * Returns the time, in milliseconds since epoch, at which each document changed, keyed by
     * document ID.
     *
     * <p>The keys are equal to {@link DocumentChangeInfo#getChangedDocumentIds} of
     * {@link #getChanges}. The map iterates in chronological order of the operation timestamps,
     * from oldest to newest, so callers can process the changed documents in the order they
     * changed.
     */
    public @NonNull Map<String, Long> getOperationTimestampsMillis() {
        return mOperationTimestampsMillis;
    }

    // Getters for the generated DocumentChangeRecordCreator, which cannot read private fields.

    @NonNull String getPackageNameForParcel() {
        return mPackageName;
    }

    @NonNull String getDatabaseNameForParcel() {
        return mDatabaseName;
    }

    @NonNull String getNamespaceForParcel() {
        return mNamespace;
    }

    @NonNull String getSchemaNameForParcel() {
        return mSchemaName;
    }

    @NonNull List<String> getDocumentIdsForParcel() {
        return mDocumentIds;
    }

    @NonNull List<Long> getTimestampsForParcel() {
        return mTimestamps;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DocumentChangeRecord)) {
            return false;
        }
        DocumentChangeRecord that = (DocumentChangeRecord) o;
        return mChanges.equals(that.mChanges)
                && mOperationTimestampsMillis.equals(that.mOperationTimestampsMillis);
    }

    @Override
    public int hashCode() {
        return ObjectsCompat.hash(mChanges, mOperationTimestampsMillis);
    }

    @Override
    public @NonNull String toString() {
        return "DocumentChangeRecord{"
                + "changes=" + mChanges
                + ", operationTimestampsMillis=" + mOperationTimestampsMillis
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
        DocumentChangeRecordCreator.writeToParcel(this, dest, flags);
    }
}
