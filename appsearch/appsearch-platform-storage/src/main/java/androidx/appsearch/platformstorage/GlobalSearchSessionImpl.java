/*
 * Copyright 2021 The Android Open Source Project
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

import android.app.appsearch.AppSearchResult;
import android.app.appsearch.BatchResultCallback;
import android.content.Context;
import android.os.Build;

import androidx.annotation.DoNotInline;
import androidx.annotation.GuardedBy;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.annotation.RestrictTo;
import androidx.appsearch.annotation.HideInPlatform;
import androidx.appsearch.app.AppSearchBatchResult;
import androidx.appsearch.app.AppSearchBlobHandle;
import androidx.appsearch.app.Features;
import androidx.appsearch.app.GenericDocument;
import androidx.appsearch.app.GetByDocumentIdRequest;
import androidx.appsearch.app.GetSchemaResponse;
import androidx.appsearch.app.GlobalSearchSession;
import androidx.appsearch.app.OpenBlobForReadResponse;
import androidx.appsearch.app.ReportSystemUsageRequest;
import androidx.appsearch.app.SearchResults;
import androidx.appsearch.app.SearchSpec;
import androidx.appsearch.exceptions.AppSearchException;
import androidx.appsearch.observer.DocumentChangeInfo;
import androidx.appsearch.observer.DocumentChangeResponse;
import androidx.appsearch.observer.ObserverCallback;
import androidx.appsearch.observer.ObserverSpec;
import androidx.appsearch.observer.OfflineObserverPaginationToken;
import androidx.appsearch.observer.SchemaChangeInfo;
import androidx.appsearch.platformstorage.converter.AppSearchBlobHandleToPlatformConverter;
import androidx.appsearch.platformstorage.converter.AppSearchResultToPlatformConverter;
import androidx.appsearch.platformstorage.converter.GenericDocumentToPlatformConverter;
import androidx.appsearch.platformstorage.converter.GetSchemaResponseToPlatformConverter;
import androidx.appsearch.platformstorage.converter.ObserverSpecToPlatformConverter;
import androidx.appsearch.platformstorage.converter.RequestToPlatformConverter;
import androidx.appsearch.platformstorage.converter.ResponseToPlatformConverter;
import androidx.appsearch.platformstorage.converter.SearchSpecToPlatformConverter;
import androidx.appsearch.platformstorage.util.BatchResultCallbackAdapter;
import androidx.collection.ArrayMap;
import androidx.collection.ArraySet;
import androidx.concurrent.futures.ResolvableFuture;
import androidx.core.util.Preconditions;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * An implementation of {@link GlobalSearchSession} which proxies to a
 * platform {@link android.app.appsearch.GlobalSearchSession}.
 */
@HideInPlatform
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RequiresApi(Build.VERSION_CODES.S)
class GlobalSearchSessionImpl implements GlobalSearchSession {
    private final android.app.appsearch.GlobalSearchSession mPlatformSession;
    private final Executor mExecutor;
    private final Context mContext;
    private final Features mFeatures;
    @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
    @Nullable
    private final PlatformConversionAdapter mAdapter;
    @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
    private final @NonNull PlatformApiAdapter mPlatformApiAdapter;

    // Management of observer callbacks.
    @GuardedBy("mObserverCallbacksLocked")
    private final Map<String, Map<ObserverCallback,
            android.app.appsearch.observer.ObserverCallback>>
            mObserverCallbacksLocked = new ArrayMap<>();

    @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
    GlobalSearchSessionImpl(
            android.app.appsearch.@NonNull GlobalSearchSession platformSession,
            @NonNull Executor executor,
            @NonNull Context context,
            @Nullable PlatformConversionAdapter adapter,
            @NonNull PlatformApiAdapter platformApiAdapter) {
        mPlatformSession = Preconditions.checkNotNull(platformSession);
        mExecutor = Preconditions.checkNotNull(executor);
        mContext = Preconditions.checkNotNull(context);
        mFeatures = new FeaturesImpl(mContext, /* isForEnterprise= */ false);
        mAdapter = adapter;
        mPlatformApiAdapter = Preconditions.checkNotNull(platformApiAdapter);
    }

    @Override
    public @NonNull ListenableFuture<AppSearchBatchResult<String, GenericDocument>>
            getByDocumentIdAsync(
                    @NonNull String packageName, @NonNull String databaseName,
                    @NonNull GetByDocumentIdRequest request) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            throw new UnsupportedOperationException(Features.GLOBAL_SEARCH_SESSION_GET_BY_ID
                    + " is not supported on this AppSearch implementation.");
        }
        Preconditions.checkNotNull(packageName);
        Preconditions.checkNotNull(databaseName);
        Preconditions.checkNotNull(request);
        ResolvableFuture<AppSearchBatchResult<String, GenericDocument>> future =
                ResolvableFuture.create();
        ApiHelperForT.getByDocumentId(mPlatformSession, packageName, databaseName,
                RequestToPlatformConverter.toPlatformGetByDocumentIdRequest(request), mExecutor,
                new BatchResultCallbackAdapter<>(
                        future, doc -> GenericDocumentToPlatformConverter.toJetpackGenericDocument(
                                doc, mAdapter)));
        return future;
    }

    @Override
    public @NonNull ListenableFuture<OpenBlobForReadResponse> openBlobForReadAsync(
            @NonNull Set<AppSearchBlobHandle> handles) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            throw new UnsupportedOperationException(Features.SCHEMA_BLOB_HANDLE
                    + " is not available on this AppSearch implementation.");
        }
        Preconditions.checkNotNull(handles);
        ResolvableFuture<OpenBlobForReadResponse> future = ResolvableFuture.create();
        Set<android.app.appsearch.AppSearchBlobHandle> platformBlobHandles =
                new ArraySet<>(handles.size());
        for (AppSearchBlobHandle jetpackHandle : handles) {
            platformBlobHandles.add(AppSearchBlobHandleToPlatformConverter
                    .toPlatformBlobHandle(jetpackHandle));
        }
        mPlatformSession.openBlobForRead(
                platformBlobHandles,
                mExecutor,
                result ->
                        AppSearchResultToPlatformConverter.platformAppSearchResultToFuture(
                                result,
                                future,
                                ResponseToPlatformConverter::toJetpackOpenBlobForReadResponse));
        return future;
    }

    @Override
    public @NonNull SearchResults search(
            @NonNull String queryExpression,
            @NonNull SearchSpec searchSpec) {
        Preconditions.checkNotNull(queryExpression);
        Preconditions.checkNotNull(searchSpec);
        android.app.appsearch.SearchResults platformSearchResults =
                mPlatformSession.search(
                        queryExpression,
                        SearchSpecToPlatformConverter.toPlatformSearchSpec(
                                mContext, searchSpec, mAdapter));
        return new SearchResultsImpl(
                platformSearchResults, searchSpec, mExecutor, mContext, mAdapter);
    }

    @Override
    public @NonNull ListenableFuture<Void> reportSystemUsageAsync(
            @NonNull ReportSystemUsageRequest request) {
        Preconditions.checkNotNull(request);
        ResolvableFuture<Void> future = ResolvableFuture.create();
        mPlatformSession.reportSystemUsage(
                RequestToPlatformConverter.toPlatformReportSystemUsageRequest(request),
                mExecutor,
                result -> AppSearchResultToPlatformConverter.platformAppSearchResultToFuture(
                        result, future));
        return future;
    }

    @Override
    public @NonNull ListenableFuture<GetSchemaResponse> getSchemaAsync(@NonNull String packageName,
            @NonNull String databaseName) {
        // Superclass is annotated with @RequiresFeature, so we shouldn't get here on an
        // unsupported build.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            throw new UnsupportedOperationException(
                    Features.GLOBAL_SEARCH_SESSION_GET_SCHEMA
                            + " is not supported on this AppSearch implementation.");
        }
        ResolvableFuture<GetSchemaResponse> future = ResolvableFuture.create();
        ApiHelperForT.getSchema(mPlatformSession, packageName, databaseName, mExecutor,
                result -> AppSearchResultToPlatformConverter.platformAppSearchResultToFuture(
                        result,
                        future,
                        GetSchemaResponseToPlatformConverter::toJetpackGetSchemaResponse));
        return future;
    }

    @Override
    public @NonNull Features getFeatures() {
        return mFeatures;
    }

    @Override
    public void registerObserverCallback(
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull Executor executor,
            @NonNull ObserverCallback observer) throws AppSearchException {
        Preconditions.checkNotNull(targetPackageName);
        Preconditions.checkNotNull(spec);
        Preconditions.checkNotNull(executor);
        Preconditions.checkNotNull(observer);
        // Superclass is annotated with @RequiresFeature, so we shouldn't get here on an
        // unsupported build.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            throw new UnsupportedOperationException(
                    Features.GLOBAL_SEARCH_SESSION_REGISTER_OBSERVER_CALLBACK
                            + " is not supported on this AppSearch implementation");
        }

        synchronized (mObserverCallbacksLocked) {
            Map<ObserverCallback, android.app.appsearch.observer.ObserverCallback>
                    observersForPackage = mObserverCallbacksLocked.get(targetPackageName);
            android.app.appsearch.observer.ObserverCallback frameworkCallback = null;
            if (observersForPackage != null) {
                frameworkCallback = observersForPackage.get(observer);
            }
            if (frameworkCallback == null) {
                // No stub is associated with this package and observer, so we must create one.
                frameworkCallback = new android.app.appsearch.observer.ObserverCallback() {
                    @Override
                    public void onSchemaChanged(
                            android.app.appsearch.observer.@NonNull SchemaChangeInfo
                                    platformSchemaChangeInfo) {
                        SchemaChangeInfo jetpackSchemaChangeInfo =
                                ObserverSpecToPlatformConverter.toJetpackSchemaChangeInfo(
                                        platformSchemaChangeInfo);
                        observer.onSchemaChanged(jetpackSchemaChangeInfo);
                    }

                    @Override
                    public void onDocumentChanged(
                            android.app.appsearch.observer.@NonNull DocumentChangeInfo
                                    platformDocumentChangeInfo) {
                        DocumentChangeInfo jetpackDocumentChangeInfo =
                                ObserverSpecToPlatformConverter.toJetpackDocumentChangeInfo(
                                        platformDocumentChangeInfo);
                        observer.onDocumentChanged(jetpackDocumentChangeInfo);
                    }
                };
            }

            // Regardless of whether this stub was fresh or not, we have to register it again
            // because the user might be supplying a different spec.
            try {
                ApiHelperForT.registerObserverCallback(mPlatformSession, targetPackageName,
                        ObserverSpecToPlatformConverter.toPlatformObserverSpec(spec), executor,
                        frameworkCallback);
            } catch (android.app.appsearch.exceptions.AppSearchException e) {
                throw new AppSearchException((int) e.getResultCode(), e.getMessage(), e.getCause());
            }

            // Now that registration has succeeded, save this stub into our in-memory cache. This
            // isn't done when errors occur because the user may not call removeObserver if
            // addObserver threw.
            if (observersForPackage == null) {
                observersForPackage = new ArrayMap<>();
                mObserverCallbacksLocked.put(targetPackageName, observersForPackage);
            }
            observersForPackage.put(observer, frameworkCallback);
        }
    }

    @Override
    public void unregisterObserverCallback(
            @NonNull String targetPackageName, @NonNull ObserverCallback observer)
            throws AppSearchException {
        Preconditions.checkNotNull(targetPackageName);
        Preconditions.checkNotNull(observer);
        // Superclass is annotated with @RequiresFeature, so we shouldn't get here on an
        // unsupported build.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            throw new UnsupportedOperationException(
                    Features.GLOBAL_SEARCH_SESSION_REGISTER_OBSERVER_CALLBACK
                            + " is not supported on this AppSearch implementation");
        }

        android.app.appsearch.observer.ObserverCallback frameworkCallback;
        synchronized (mObserverCallbacksLocked) {
            Map<ObserverCallback, android.app.appsearch.observer.ObserverCallback>
                    observersForPackage = mObserverCallbacksLocked.get(targetPackageName);
            if (observersForPackage == null) {
                return; // No observers registered for this package. Nothing to do.
            }
            frameworkCallback = observersForPackage.get(observer);
            if (frameworkCallback == null) {
                return;  // No such observer registered. Nothing to do.
            }

            try {
                ApiHelperForT.unregisterObserverCallback(mPlatformSession, targetPackageName,
                        frameworkCallback);
            } catch (android.app.appsearch.exceptions.AppSearchException e) {
                throw new AppSearchException((int) e.getResultCode(), e.getMessage(), e.getCause());
            }

            // Only remove from the in-memory map once removal from the service side succeeds
            observersForPackage.remove(observer);
            if (observersForPackage.isEmpty()) {
                mObserverCallbacksLocked.remove(targetPackageName);
            }
        }
    }

    @androidx.appsearch.app.ExperimentalAppSearchApi
    @Override
    public @NonNull ListenableFuture<DocumentChangeResponse> getDocumentChangesAsync(
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull OfflineObserverPaginationToken paginationToken) {
        Preconditions.checkNotNull(targetPackageName);
        Preconditions.checkNotNull(spec);
        Preconditions.checkNotNull(paginationToken);
        // The platform API is not yet available in the SDK, so the call is delegated to the
        // adapter, which throws UnsupportedOperationException unless overridden.
        return mPlatformApiAdapter.getDocumentChanges(
                mPlatformSession, targetPackageName, spec, paginationToken, mExecutor);
    }

    @Override
    public void close() {
        mPlatformSession.close();
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static class ApiHelperForT {
        private ApiHelperForT() {
            // This class is not instantiable.
        }

        @DoNotInline
        static void getByDocumentId(android.app.appsearch.GlobalSearchSession platformSession,
                String packageName, String databaseName,
                android.app.appsearch.GetByDocumentIdRequest request, Executor executor,
                BatchResultCallback<String, android.app.appsearch.GenericDocument> callback) {
            platformSession.getByDocumentId(packageName, databaseName, request, executor, callback);
        }

        @DoNotInline
        static void getSchema(android.app.appsearch.GlobalSearchSession platformSessions,
                String packageName, String databaseName, Executor executor,
                Consumer<AppSearchResult<android.app.appsearch.GetSchemaResponse>> callback) {
            platformSessions.getSchema(packageName, databaseName, executor, callback);
        }

        @DoNotInline
        static void registerObserverCallback(
                android.app.appsearch.GlobalSearchSession platformSession, String targetPackageName,
                android.app.appsearch.observer.ObserverSpec spec, Executor executor,
                android.app.appsearch.observer.ObserverCallback observer)
                throws android.app.appsearch.exceptions.AppSearchException {
            platformSession.registerObserverCallback(targetPackageName, spec, executor, observer);
        }

        @DoNotInline
        static void unregisterObserverCallback(
                android.app.appsearch.GlobalSearchSession platformSession, String targetPackageName,
                android.app.appsearch.observer.ObserverCallback observer)
                throws android.app.appsearch.exceptions.AppSearchException {
            platformSession.unregisterObserverCallback(targetPackageName, observer);
        }
    }
}
