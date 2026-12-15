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

// @exportToFramework:skipFile()
package androidx.appsearch.testutil;

import androidx.annotation.RestrictTo;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.observer.DocumentChangeResponse.CompletenessRecord;
import androidx.appsearch.observer.DocumentChangeResponse;
import androidx.appsearch.observer.ObserverSpec;
import androidx.appsearch.observer.OfflineObserverPaginationToken;
import androidx.appsearch.platformstorage.PlatformApiAdapter;
import androidx.concurrent.futures.ResolvableFuture;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.concurrent.Executor;

/**
 * A test implementation of {@link PlatformApiAdapter} that captures parameters and returns a
 * fixed response.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@ExperimentalAppSearchApi
public class TestPlatformApiAdapter implements PlatformApiAdapter {
    /** The response returned by {@link #getDocumentChanges}. */
    public static final DocumentChangeResponse DOCUMENT_CHANGE_RESPONSE =
            new DocumentChangeResponse(
                    Collections.emptyList(),
                    /*hasMoreChanges=*/true,
                    new OfflineObserverPaginationToken(/*lastSyncTimestampMillis=*/5678L),
                    new CompletenessRecord(CompletenessRecord.COMPLETENESS_RECORD_COMPLETE,
                            /*deletionCutoffTimestampMillis=*/0));

    private int mGetDocumentChangesCallCount;
    private android.app.appsearch.GlobalSearchSession mPlatformSession;
    private String mTargetPackageName;
    private ObserverSpec mSpec;
    private OfflineObserverPaginationToken mPaginationToken;
    private Executor mExecutor;

    /** Returns the number of times {@link #getDocumentChanges} has been called. */
    public int getGetDocumentChangesCallCount() {
        return mGetDocumentChangesCallCount;
    }

    public android.app.appsearch.@Nullable GlobalSearchSession getPlatformSession() {
        return mPlatformSession;
    }

    public @Nullable String getTargetPackageName() {
        return mTargetPackageName;
    }

    public @Nullable ObserverSpec getSpec() {
        return mSpec;
    }

    public @Nullable OfflineObserverPaginationToken getPaginationToken() {
        return mPaginationToken;
    }

    public @Nullable Executor getExecutor() {
        return mExecutor;
    }

    @Override
    public @NonNull ListenableFuture<DocumentChangeResponse> getDocumentChanges(
            android.app.appsearch.@NonNull GlobalSearchSession platformSession,
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull OfflineObserverPaginationToken paginationToken,
            @NonNull Executor executor) {
        mGetDocumentChangesCallCount++;
        mPlatformSession = platformSession;
        mTargetPackageName = targetPackageName;
        mSpec = spec;
        mPaginationToken = paginationToken;
        mExecutor = executor;
        ResolvableFuture<DocumentChangeResponse> future = ResolvableFuture.create();
        future.set(DOCUMENT_CHANGE_RESPONSE);
        return future;
    }
}
