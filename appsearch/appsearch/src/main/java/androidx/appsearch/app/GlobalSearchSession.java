/*
 * Copyright 2020 The Android Open Source Project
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
// @exportToFramework:skipFile()
package androidx.appsearch.app;

import androidx.annotation.RequiresFeature;
import androidx.annotation.RestrictTo;
import androidx.appsearch.flags.FlaggedApi;
import androidx.appsearch.flags.Flags;
import androidx.appsearch.observer.DocumentChangeResponse;
import androidx.appsearch.observer.ObserverSpec;
import androidx.appsearch.observer.OfflineObserverPaginationToken;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;

import java.io.Closeable;
import java.util.Set;

/**
 * Provides a connection to all AppSearch databases the querying application has been
 * granted access to.
 *
 * <p>In addition to the querying methods available in {@link ReadOnlyGlobalSearchSession}, this
 * interface may support write operations such as {@link #reportSystemUsageAsync}.
 *
 * <p>All implementations of this interface must be thread safe.
 *
 * @see AppSearchSession
 */
public interface GlobalSearchSession extends ReadOnlyGlobalSearchSession, Closeable {
    /**
     * Opens a batch of AppSearch Blobs for reading.
     *
     * <p>See {@link AppSearchSession#openBlobForReadAsync} for a general description when a blob
     * is open for read.
     *
     * <p class="caution">
     * The returned {@link OpenBlobForReadResponse} must be closed after use to avoid
     * resource leaks. Failing to close it will result in system file descriptor exhaustion.
     * </p>
     *
     * @param handles The {@link AppSearchBlobHandle}s that identifies the blobs.
     * @return a response containing the readable file descriptors.
     *
     * @see GenericDocument.Builder#setPropertyBlobHandle
     *
     */
    @RequiresFeature(
            enforcement = "androidx.appsearch.app.Features#isFeatureSupported",
            name = Features.SCHEMA_BLOB_HANDLE)
    default @NonNull ListenableFuture<OpenBlobForReadResponse> openBlobForReadAsync(
            @NonNull Set<AppSearchBlobHandle> handles) {
        throw new UnsupportedOperationException(Features.SCHEMA_BLOB_HANDLE
                + " is not available on this AppSearch implementation.");
    }

    /**
     * Gets the Data Encryption Keys (DEKs) of a batch of encrypted blobs, wrapped with the public
     * key of a trusted component.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            enforcement = "androidx.appsearch.app.Features#isFeatureSupported",
            name = Features.ENCRYPTED_BLOB)
    default @NonNull ListenableFuture<GetWrappedBlobEncryptionKeysResponse>
            getWrappedBlobEncryptionKeysAsync(
                    @NonNull GetWrappedBlobEncryptionKeysRequest request) {
        throw new UnsupportedOperationException(Features.ENCRYPTED_BLOB
                + " is not available on this AppSearch implementation.");
    }

    /**
     * Reports that a particular document has been used from a system surface.
     *
     * <p>See {@link AppSearchSession#reportUsageAsync} for a general description of document usage,
     * as well as an API that can be used by the app itself.
     *
     * <p>Usage reported via this method is accounted separately from usage reported via
     * {@link AppSearchSession#reportUsageAsync} and may be accessed using the constants
     * {@link SearchSpec#RANKING_STRATEGY_SYSTEM_USAGE_COUNT} and
     * {@link SearchSpec#RANKING_STRATEGY_SYSTEM_USAGE_LAST_USED_TIMESTAMP}.
     *
     * @return The pending result of performing this operation which resolves to {@code null} on
     *     success. The pending result will be completed with an
     *     {@link androidx.appsearch.exceptions.AppSearchException} with a code of
     *     {@link AppSearchResult#RESULT_SECURITY_ERROR} if this API is invoked by an app which
     *     is not part of the system.
     */
    @NonNull ListenableFuture<Void> reportSystemUsageAsync(
            @NonNull ReportSystemUsageRequest request);

    /**
     * Retrieves the documents owned by {@code targetPackageName} that were added, updated or
     * removed after the point in time described by {@code paginationToken}, and that match the
     * given {@link ObserverSpec}.
     *
     * <p>Only changes to documents whose schema types are visible to the caller are returned. If
     * the data owned by {@code targetPackageName} is not visible to the caller, or no package
     * matching {@code targetPackageName} exists, an empty {@link DocumentChangeResponse} is
     * returned.
     *
     * <p>If {@link ObserverSpec#getFilterSchemas} is empty, changes to documents of all schema
     * types visible to the caller are returned. Otherwise, only changes to documents whose schema
     * type is in {@link ObserverSpec#getFilterSchemas} are returned.
     *
     * <p>A {@link androidx.appsearch.observer.DocumentChangeRecord} does not convey what kind of
     * change occurred, nor the old or new values of the document. It is up to the caller to use the
     * returned document IDs to look up what has changed.
     *
     * <p>Results are paginated. To start retrieving changes, pass an
     * {@link OfflineObserverPaginationToken} constructed with the time from which changes are
     * wanted. If {@link DocumentChangeResponse#hasMoreChanges} is {@code true}, call this
     * method again with {@link DocumentChangeResponse#getNextPaginationToken} to retrieve the next
     * page of changes. Retrieving changes is idempotent, so callers should be prepared to process
     * the same change more than once.
     *
     * <p>Removed documents are only retained for a limited time, so changes for documents that
     * were removed a long time ago may be missing.
     *
     * <p>Changes to documents whose schema type no longer exists are not returned, because the
     * caller's visibility to that schema type can no longer be checked. For example, if a schema
     * type is removed, or {@code targetPackageName} is uninstalled, its documents are deleted but
     * no removals are reported for them. Callers that keep a copy of this data won't be told
     * that those documents are gone.
     *
     * <p>This feature may not be available in all implementations. Check
     * {@link Features#GLOBAL_SEARCH_SESSION_GET_DOCUMENT_CHANGES} before calling this method.
     *
     * @param targetPackageName the package whose document changes to retrieve.
     * @param spec              specification of what types of changes to retrieve.
     * @param paginationToken   the token describing from which point in time to retrieve changes.
     * @return a {@link ListenableFuture} which resolves to a {@link DocumentChangeResponse}.
     * @throws UnsupportedOperationException if this feature is not available on this
     *                                       AppSearch implementation.
     */
    // TODO(b/568469783): unhide the API once offline observers are ready.
    // TODO(b/597007759): Move to ReadOnlyGlobalSearchSession if EnterpriseGlobalSearchSession
    //  support is added.
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            enforcement = "androidx.appsearch.app.Features#isFeatureSupported",
            name = Features.GLOBAL_SEARCH_SESSION_GET_DOCUMENT_CHANGES)
    @FlaggedApi(Flags.FLAG_ENABLE_OFFLINE_OBSERVERS)
    @ExperimentalAppSearchApi
    default @NonNull ListenableFuture<DocumentChangeResponse> getDocumentChangesAsync(
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull OfflineObserverPaginationToken paginationToken) {
        throw new UnsupportedOperationException(
                Features.GLOBAL_SEARCH_SESSION_GET_DOCUMENT_CHANGES
                        + " is not available on this AppSearch implementation.");
    }

    /** Closes the {@link GlobalSearchSession}. */
    @Override
    void close();
}
