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

import android.annotation.SuppressLint;
import android.app.appsearch.AppSearchManager;
import android.content.Context;
import android.os.Build;

import androidx.annotation.DoNotInline;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.annotation.RequiresExtension;
import androidx.annotation.RequiresFeature;
import androidx.annotation.RestrictTo;
import androidx.appsearch.app.AppSearchEnvironmentFactory;
import androidx.appsearch.app.AppSearchSession;
import androidx.appsearch.app.EnterpriseGlobalSearchSession;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.Features;
import androidx.appsearch.app.GlobalSearchSession;
import androidx.appsearch.exceptions.AppSearchException;
import androidx.appsearch.platformstorage.converter.SearchContextToPlatformConverter;
import androidx.appsearch.platformstorage.util.AppSearchVersionUtil;
import androidx.concurrent.futures.ResolvableFuture;
import androidx.core.os.BuildCompat;
import androidx.core.util.Preconditions;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * An AppSearch storage system which stores data in the central AppSearch service, available on
 * Android S+.
 */
@RequiresApi(Build.VERSION_CODES.S)
public final class PlatformStorage {

    private PlatformStorage() {
    }

    /** Contains information about how to create the search session. */
    public static final class SearchContext {
        final Context mContext;
        final String mDatabaseName;
        final Executor mExecutor;
        @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
        @NonNull
        final PlatformConversionAdapter mPlatformConversionAdapter;

        @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
        SearchContext(@NonNull Context context, @NonNull String databaseName,
                @NonNull Executor executor,
                @NonNull PlatformConversionAdapter platformConversionAdapter) {
            mContext = Preconditions.checkNotNull(context);
            mDatabaseName = Preconditions.checkNotNull(databaseName);
            mExecutor = Preconditions.checkNotNull(executor);
            mPlatformConversionAdapter = Preconditions.checkNotNull(platformConversionAdapter);
        }

        /**
         * Returns the {@link Context} associated with the {@link AppSearchSession}
         */
        public @NonNull Context getContext() {
            return mContext;
        }

        /**
         * Returns the name of the database to create or open.
         */
        public @NonNull String getDatabaseName() {
            return mDatabaseName;
        }

        /**
         * Returns the worker executor associated with {@link AppSearchSession}.
         *
         * <p>If an executor is not provided to {@link Builder}, the AppSearch default executor will
         * be returned. You should never cast the executor to
         * {@link java.util.concurrent.ExecutorService} and call
         * {@link ExecutorService#shutdownNow()}. It will cancel the futures it's returned. And
         * since {@link Executor#execute} won't return anything, we will hang forever waiting for
         * the execution.
         */
        public @NonNull Executor getWorkerExecutor() {
            return mExecutor;
        }

        /**
         * Returns the {@link PlatformConversionAdapter} associated with {@link AppSearchSession}.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @ExperimentalAppSearchApi
        public @NonNull PlatformConversionAdapter getPlatformConversionAdapter() {
            return mPlatformConversionAdapter;
        }

        /** Builder for {@link SearchContext} objects. */
        public static final class Builder {
            private final Context mContext;
            private final String mDatabaseName;
            private Executor mExecutor;
            @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
            @NonNull
            private PlatformConversionAdapter mPlatformConversionAdapter;

            /**
             * Creates a {@link SearchContext.Builder} instance.
             *
             * <p>{@link AppSearchSession} will create or open a database under the given name.
             *
             * <p>Databases with different names are fully separate with distinct schema types,
             * namespaces, and documents.
             *
             * <p>The database name cannot contain {@code '/'}.
             *
             * <p>The database name will be visible to all system UI or third-party applications
             * that have been granted access to any of the database's documents (for example,
             * using {@link
             * androidx.appsearch.app.SetSchemaRequest.Builder#setSchemaTypeVisibilityForPackage}).
             *
             * <p>When {@link Features#SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS} is supported, an
             * attribution tag set by {@link Context#createAttributionContext} will govern access
             * to schemas with visibility restricted by attribution tags (see {@link
             * androidx.appsearch.app.SchemaVisibilityConfig.Builder#setAllowedPackageWithTags}).
             *
             * @param context The context used as the parent of the created SearchContext
             * @param databaseName The name of the database.
             * @throws IllegalArgumentException if the databaseName contains {@code '/'}.
             */
            @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
            public Builder(@NonNull Context context, @NonNull String databaseName) {
                mContext = Preconditions.checkNotNull(context);
                Preconditions.checkNotNull(databaseName);
                if (databaseName.contains("/")) {
                    throw new IllegalArgumentException("Database name cannot contain '/'");
                }
                mDatabaseName = databaseName;
                mPlatformConversionAdapter = new UnsupportedPlatformConversionAdapter();
            }

            /**
             * Sets the worker executor associated with {@link AppSearchSession}.
             *
             * <p>If an executor is not provided, the AppSearch default executor will be used.
             *
             * @param executor the worker executor used to run heavy background tasks.
             */
            public @NonNull Builder setWorkerExecutor(@NonNull Executor executor) {
                mExecutor = Preconditions.checkNotNull(executor);
                return this;
            }

            /**
             * Sets the {@link PlatformConversionAdapter} associated with {@link AppSearchSession}.
             */
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
            @ExperimentalAppSearchApi
            public @NonNull Builder setPlatformConversionAdapter(
                    @NonNull PlatformConversionAdapter platformConversionAdapter) {
                mPlatformConversionAdapter = Preconditions.checkNotNull(platformConversionAdapter);
                return this;
            }

            /** Builds a {@link SearchContext} instance. */
            public @NonNull SearchContext build() {
                if (mExecutor == null) {
                    mExecutor = EXECUTOR;
                }
                return new SearchContext(mContext, mDatabaseName, mExecutor,
                        mPlatformConversionAdapter);
            }
        }
    }

    /** Contains information relevant to creating a global search session. */
    public static final class GlobalSearchContext {
        final Context mContext;
        final Executor mExecutor;
        @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
        @NonNull
        final PlatformConversionAdapter mAdapter;
        @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
        @NonNull
        final PlatformApiAdapter mPlatformApiAdapter;

        @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
        GlobalSearchContext(@NonNull Context context, @NonNull Executor executor,
                @NonNull PlatformConversionAdapter adapter,
                @NonNull PlatformApiAdapter platformApiAdapter) {
            mContext = Preconditions.checkNotNull(context);
            mExecutor = Preconditions.checkNotNull(executor);
            mAdapter = Preconditions.checkNotNull(adapter);
            mPlatformApiAdapter = Preconditions.checkNotNull(platformApiAdapter);
        }

        /**
         * Returns the {@link Context} associated with the {@link GlobalSearchSession}
         */
        public @NonNull Context getContext() {
            return mContext;
        }

        /**
         * Returns the worker executor associated with {@link GlobalSearchSession}.
         *
         * <p>If an executor is not provided to {@link Builder}, the AppSearch default executor will
         * be returned. You should never cast the executor to
         * {@link java.util.concurrent.ExecutorService} and call
         * {@link ExecutorService#shutdownNow()}. It will cancel the futures it's returned. And
         * since {@link Executor#execute} won't return anything, we will hang forever waiting for
         * the execution.
         */
        public @NonNull Executor getWorkerExecutor() {
            return mExecutor;
        }

        /**
         * Returns the {@link PlatformConversionAdapter} associated with
         * {@link GlobalSearchSession}.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @ExperimentalAppSearchApi
        public @NonNull PlatformConversionAdapter getPlatformConversionAdapter() {
            return mAdapter;
        }

        /**
         * Returns the {@link PlatformApiAdapter} associated with {@link GlobalSearchSession}.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @ExperimentalAppSearchApi
        public @NonNull PlatformApiAdapter getPlatformApiAdapter() {
            return mPlatformApiAdapter;
        }

        /** Builder for {@link GlobalSearchContext} objects. */
        public static final class Builder {
            private final Context mContext;
            private Executor mExecutor;
            @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
            @NonNull
            private PlatformConversionAdapter mAdapter;
            @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
            @NonNull
            private PlatformApiAdapter mPlatformApiAdapter;

            /**
             * Creates a {@link GlobalSearchContext.Builder} instance.
             *
             * <p>When {@link Features#SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS} is supported, an
             * attribution tag set by {@link Context#createAttributionContext} will govern access
             * to schemas with visibility restricted by attribution tags (see {@link
             * androidx.appsearch.app.SchemaVisibilityConfig.Builder#setAllowedPackageWithTags}).
             *
             * @param context The context used as the parent of the created GlobalSearchContext
             */
            @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
            public Builder(@NonNull Context context) {
                mContext = Preconditions.checkNotNull(context);
                mAdapter = new UnsupportedPlatformConversionAdapter();
                mPlatformApiAdapter = new UnsupportedPlatformApiAdapter();
            }

            /**
             * Sets the worker executor associated with {@link GlobalSearchSession}.
             *
             * <p>If an executor is not provided, the AppSearch default executor will be used.
             *
             * @param executor the worker executor used to run heavy background tasks.
             */
            public @NonNull Builder setWorkerExecutor(@NonNull Executor executor) {
                Preconditions.checkNotNull(executor);
                mExecutor = executor;
                return this;
            }

            /**
             * Sets the {@link PlatformConversionAdapter} associated with
             * {@link GlobalSearchSession}.
             */
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
            @ExperimentalAppSearchApi
            public @NonNull Builder setPlatformConversionAdapter(
                    @NonNull PlatformConversionAdapter adapter) {
                Preconditions.checkNotNull(adapter);
                mAdapter = adapter;
                return this;
            }

            /**
             * Sets the {@link PlatformApiAdapter} associated with {@link GlobalSearchSession}.
             */
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
            @ExperimentalAppSearchApi
            public @NonNull Builder setPlatformApiAdapter(
                    @NonNull PlatformApiAdapter platformApiAdapter) {
                mPlatformApiAdapter = Preconditions.checkNotNull(platformApiAdapter);
                return this;
            }

            /** Builds a {@link GlobalSearchContext} instance. */
            @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
            public @NonNull GlobalSearchContext build() {
                if (mExecutor == null) {
                    mExecutor = EXECUTOR;
                }
                return new GlobalSearchContext(mContext, mExecutor, mAdapter, mPlatformApiAdapter);
            }
        }
    }

    // Never call Executor.shutdownNow(), it will cancel the futures it's returned. And since
    // execute() won't return anything, we will hang forever waiting for the execution.
    // AppSearch multi-thread execution is guarded by Read & Write Lock in AppSearchImpl, all
    // mutate requests will need to gain write lock and query requests need to gain read lock.
    static final Executor EXECUTOR = AppSearchEnvironmentFactory.getEnvironmentInstance()
            .createCachedThreadPoolExecutor();

    /**
     * Opens a new {@link AppSearchSession} on this storage.
     *
     * @param context The {@link SearchContext} contains all information to create a new
     *                {@link AppSearchSession}
     */
    @SuppressLint("WrongConstant")
    public static @NonNull ListenableFuture<AppSearchSession> createSearchSessionAsync(
            @NonNull SearchContext context) {
        Preconditions.checkNotNull(context);
        AppSearchManager appSearchManager =
                context.mContext.getSystemService(AppSearchManager.class);
        ResolvableFuture<AppSearchSession> future = ResolvableFuture.create();
        appSearchManager.createSearchSession(
                SearchContextToPlatformConverter.toPlatformSearchContext(context),
                context.mExecutor,
                result -> {
                    if (result.isSuccess()) {
                        future.set(
                                new SearchSessionImpl(result.getResultValue(), context.mExecutor,
                                        context.mContext, context.mPlatformConversionAdapter));
                    } else {
                        // Without the SuppressLint annotation on the method, this line causes a
                        // lint error because getResultCode isn't defined as returning a value from
                        // AppSearchResult.ResultCode
                        future.setException(
                                new AppSearchException(
                                        result.getResultCode(), result.getErrorMessage()));
                    }
                });
        return future;
    }

    /**
     * Opens a new {@link GlobalSearchSession} on this storage.
     */
    @SuppressLint("WrongConstant")
    public static @NonNull ListenableFuture<GlobalSearchSession> createGlobalSearchSessionAsync(
            @NonNull GlobalSearchContext context) {
        Preconditions.checkNotNull(context);
        AppSearchManager appSearchManager =
                context.mContext.getSystemService(AppSearchManager.class);
        ResolvableFuture<GlobalSearchSession> future = ResolvableFuture.create();
        appSearchManager.createGlobalSearchSession(
                context.mExecutor,
                result -> {
                    if (result.isSuccess()) {
                        future.set(new GlobalSearchSessionImpl(
                                result.getResultValue(),
                                context.mExecutor,
                                context.mContext,
                                context.mAdapter,
                                context.mPlatformApiAdapter));
                    } else {
                        // Without the SuppressLint annotation on the method, this line causes a
                        // lint error because getResultCode isn't defined as returning a value from
                        // AppSearchResult.ResultCode
                        future.setException(
                                new AppSearchException(
                                        result.getResultCode(), result.getErrorMessage()));
                    }
                });
        return future;
    }

    /**
     * Opens a new {@link EnterpriseGlobalSearchSession} on this storage.
     */
    @RequiresFeature(
            enforcement = "androidx.appsearch.app.Features#isFeatureSupported",
            name = Features.ENTERPRISE_GLOBAL_SEARCH_SESSION)
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @SuppressLint({"WrongConstant", "ObsoleteSdkInt"})
    public static @NonNull ListenableFuture<EnterpriseGlobalSearchSession>
            createEnterpriseGlobalSearchSessionAsync(@NonNull GlobalSearchContext context) {
        if (BuildCompat.T_EXTENSION_INT >= AppSearchVersionUtil.TExtensionVersions.V_BASE) {
            Preconditions.checkNotNull(context);
            AppSearchManager appSearchManager =
                    context.mContext.getSystemService(AppSearchManager.class);
            ResolvableFuture<EnterpriseGlobalSearchSession> future = ResolvableFuture.create();
            ApiHelperForSdkExtensionVBase.createEnterpriseGlobalSearchSession(
                    appSearchManager,
                    context.mExecutor,
                    result -> ApiHelperForSdkExtensionVBase.setEnterpriseSearchSessionFuture(
                            context,
                            result, future));
            return future;
        } else {
            throw new UnsupportedOperationException(
                    Features.ENTERPRISE_GLOBAL_SEARCH_SESSION
                            + " is not supported on this AppSearch implementation");
        }
    }

    /**
     * Returns the {@link Features} to check for the availability of certain features for this
     * AppSearch storage.
     */
    @ExperimentalAppSearchApi
    public static @NonNull Features getFeatures(@NonNull Context context) {
        return new FeaturesImpl(context, /* isForEnterprise= */ false);
    }

    @RequiresExtension(extension = Build.VERSION_CODES.TIRAMISU,
            version = AppSearchVersionUtil.TExtensionVersions.V_BASE)
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static class ApiHelperForSdkExtensionVBase {
        private ApiHelperForSdkExtensionVBase() {
            // This class is not instantiable.
        }

        @DoNotInline
        static void createEnterpriseGlobalSearchSession(@NonNull AppSearchManager appSearchManager,
                @NonNull Executor executor,
                @NonNull Consumer<android.app.appsearch.AppSearchResult<
                        android.app.appsearch.EnterpriseGlobalSearchSession>> callback) {
            appSearchManager.createEnterpriseGlobalSearchSession(executor, callback);
        }

        @SuppressLint("WrongConstant")
        @DoNotInline
        static void setEnterpriseSearchSessionFuture(
                PlatformStorage.GlobalSearchContext context,
                android.app.appsearch.AppSearchResult<
                        android.app.appsearch.EnterpriseGlobalSearchSession> result,
                ResolvableFuture<EnterpriseGlobalSearchSession> future) {
            if (result.isSuccess()) {
                future.set(new EnterpriseGlobalSearchSessionImpl(
                        result.getResultValue(),
                        context.mExecutor,
                        context.mContext,
                        context.mAdapter));
            } else {
                // Without the SuppressLint annotation on the method, this line causes a
                // lint error because getResultCode isn't defined as returning a value from
                // AppSearchResult.ResultCode
                future.setException(
                        new AppSearchException(
                                result.getResultCode(), result.getErrorMessage()));
            }
        }
    }
}
