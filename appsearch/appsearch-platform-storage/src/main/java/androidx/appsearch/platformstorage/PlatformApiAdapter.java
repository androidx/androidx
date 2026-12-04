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

package androidx.appsearch.platformstorage;

import androidx.annotation.RestrictTo;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.Features;
import androidx.appsearch.observer.DocumentChangeResponse;
import androidx.appsearch.observer.ObserverSpec;
import androidx.appsearch.observer.OfflineObserverPaginationToken;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;

import java.util.concurrent.Executor;

/**
 * Adapter to handle Jetpack AppSearch {@link androidx.appsearch.app.AppSearchSession} and
 * {@link androidx.appsearch.app.GlobalSearchSession} methods whose platform APIs are not yet
 * available in the SDK.
 *
 * <p>Unlike {@link PlatformConversionAdapter}, which converts request and response objects, this
 * adapter invokes the platform session APIs themselves.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@ExperimentalAppSearchApi
public interface PlatformApiAdapter {
    // --- GlobalSearchSession ---

    /**
     * Handles retrieving document changes from the platform for
     * {@link androidx.appsearch.app.GlobalSearchSession#getDocumentChangesAsync}.
     *
     * <p>An implementation should call the platform API on {@code platformSession} and convert
     * the result into a Jetpack {@link DocumentChangeResponse}.
     *
     * @param platformSession   the platform session to retrieve document changes from.
     * @param targetPackageName the package whose document changes to retrieve.
     * @param spec              specification of what types of changes to retrieve.
     * @param paginationToken   the token describing from which point in time to retrieve changes.
     * @param executor          the executor on which to invoke the platform callback.
     * @return a {@link ListenableFuture} which resolves to a {@link DocumentChangeResponse}.
     */
    default @NonNull ListenableFuture<DocumentChangeResponse> getDocumentChanges(
            android.app.appsearch.@NonNull GlobalSearchSession platformSession,
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull OfflineObserverPaginationToken paginationToken,
            @NonNull Executor executor) {
        throw new UnsupportedOperationException(
                Features.GLOBAL_SEARCH_SESSION_GET_DOCUMENT_CHANGES
                        + " is not available on this AppSearch implementation.");
    }
}
