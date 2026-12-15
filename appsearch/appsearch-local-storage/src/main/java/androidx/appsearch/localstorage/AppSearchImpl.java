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

package androidx.appsearch.localstorage;

import static androidx.appsearch.app.AppSearchResult.RESULT_SECURITY_ERROR;
import static androidx.appsearch.app.AppSearchResult.throwableToFailedResult;
import static androidx.appsearch.app.InternalSetSchemaResponse.newFailedSetSchemaResponse;
import static androidx.appsearch.app.InternalSetSchemaResponse.newSuccessfulSetSchemaResponse;
import static androidx.appsearch.localstorage.util.PrefixUtil.addPrefixToDocument;
import static androidx.appsearch.localstorage.util.PrefixUtil.createPrefix;
import static androidx.appsearch.localstorage.util.PrefixUtil.getDatabaseName;
import static androidx.appsearch.localstorage.util.PrefixUtil.getPackageName;
import static androidx.appsearch.localstorage.util.PrefixUtil.getPrefix;
import static androidx.appsearch.localstorage.util.PrefixUtil.removePrefix;
import static androidx.appsearch.localstorage.util.PrefixUtil.removePrefixesFromSchemaType;

import android.accounts.Account;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.util.Pair;

import androidx.annotation.GuardedBy;
import androidx.annotation.OptIn;
import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.appsearch.annotation.CanIgnoreReturnValue;
import androidx.appsearch.annotation.HideInPlatform;
import androidx.appsearch.app.AppSearchBatchResult;
import androidx.appsearch.app.AppSearchBlobHandle;
import androidx.appsearch.app.AppSearchResult;
import androidx.appsearch.app.AppSearchSchema;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.GenericDocument;
import androidx.appsearch.app.GetByDocumentIdRequest;
import androidx.appsearch.app.GetSchemaResponse;
import androidx.appsearch.app.InternalPutDocumentResponse;
import androidx.appsearch.app.InternalSetSchemaResponse;
import androidx.appsearch.app.InternalVisibilityConfig;
import androidx.appsearch.app.JoinSpec;
import androidx.appsearch.app.PackageIdentifier;
import androidx.appsearch.app.PropertyPath;
import androidx.appsearch.app.SchemaVisibilityConfig;
import androidx.appsearch.app.SearchResult;
import androidx.appsearch.app.SearchResultPage;
import androidx.appsearch.app.SearchSpec;
import androidx.appsearch.app.SearchSuggestionResult;
import androidx.appsearch.app.SearchSuggestionSpec;
import androidx.appsearch.app.SetSchemaResponse;
import androidx.appsearch.app.StorageInfo;
import androidx.appsearch.app.WrappedBlobEncryptionKey;
import androidx.appsearch.exceptions.AppSearchException;
import androidx.appsearch.flags.Flags;
import androidx.appsearch.flags.RequiresFlag;
import androidx.appsearch.localstorage.converter.BlobHandleToProtoConverter;
import androidx.appsearch.localstorage.converter.GenericDocumentToProtoConverter;
import androidx.appsearch.localstorage.converter.ResultCodeToProtoConverter;
import androidx.appsearch.localstorage.converter.SchemaToProtoConverter;
import androidx.appsearch.localstorage.converter.SearchResultToProtoConverter;
import androidx.appsearch.localstorage.converter.SearchSpecToProtoConverter;
import androidx.appsearch.localstorage.converter.SearchSuggestionSpecToProtoConverter;
import androidx.appsearch.localstorage.converter.SetSchemaResponseToProtoConverter;
import androidx.appsearch.localstorage.converter.TypePropertyPathToProtoConverter;
import androidx.appsearch.localstorage.lock.AppSearchReadWriteLock;
import androidx.appsearch.localstorage.lock.UpgradeableReadWriteLock;
import androidx.appsearch.localstorage.stats.CallStats;
import androidx.appsearch.localstorage.stats.InitializeStats;
import androidx.appsearch.localstorage.stats.OptimizeStats;
import androidx.appsearch.localstorage.stats.PersistToDiskStats;
import androidx.appsearch.localstorage.stats.PutDocumentStats;
import androidx.appsearch.localstorage.stats.QueryStats;
import androidx.appsearch.localstorage.stats.RemoveStats;
import androidx.appsearch.localstorage.stats.SetSchemaStats;
import androidx.appsearch.localstorage.util.PrefixUtil;
import androidx.appsearch.localstorage.visibilitystore.CallerAccess;
import androidx.appsearch.localstorage.visibilitystore.PccEncapsulationUtil;
import androidx.appsearch.localstorage.visibilitystore.VisibilityChecker;
import androidx.appsearch.localstorage.visibilitystore.VisibilityStore;
import androidx.appsearch.localstorage.visibilitystore.VisibilityUtil;
import androidx.appsearch.observer.DocumentChangeInfo;
import androidx.appsearch.observer.DocumentChangeRecord;
import androidx.appsearch.observer.DocumentChangeResponse.CompletenessRecord;
import androidx.appsearch.observer.DocumentChangeResponse;
import androidx.appsearch.observer.ObserverCallback;
import androidx.appsearch.observer.ObserverSpec;
import androidx.appsearch.observer.OfflineObserverPaginationToken;
import androidx.appsearch.stats.BaseStats;
import androidx.appsearch.util.LogUtil;
import androidx.collection.ArrayMap;
import androidx.collection.ArraySet;
import androidx.core.util.ObjectsCompat;
import androidx.core.util.Preconditions;

import com.google.android.appsearch.proto.AccountProto;
import com.google.android.icing.IcingSearchEngine;
import com.google.android.icing.IcingSearchEngineInterface;
import com.google.android.icing.proto.BatchGetResultProto;
import com.google.android.icing.proto.BatchPutResultProto;
import com.google.android.icing.proto.BlobKeyProto;
import com.google.android.icing.proto.BlobProto;
import com.google.android.icing.proto.DebugInfoProto;
import com.google.android.icing.proto.DebugInfoResultProto;
import com.google.android.icing.proto.DebugInfoVerbosity;
import com.google.android.icing.proto.DeleteByQueryResultProto;
import com.google.android.icing.proto.DeleteResultProto;
import com.google.android.icing.proto.DocumentChangeResponseProto;
import com.google.android.icing.proto.DocumentProto;
import com.google.android.icing.proto.DocumentStorageInfoProto;
import com.google.android.icing.proto.GetAllNamespacesResultProto;
import com.google.android.icing.proto.GetDocumentChangesRequestProto;
import com.google.android.icing.proto.GetNextPageRequestProto;
import com.google.android.icing.proto.GetOptimizeInfoResultProto;
import com.google.android.icing.proto.GetResultProto;
import com.google.android.icing.proto.GetResultSpecProto;
import com.google.android.icing.proto.GetSchemaResultProto;
import com.google.android.icing.proto.HandleExpiredDocumentsResultProto;
import com.google.android.icing.proto.IcingSearchEngineOptions;
import com.google.android.icing.proto.InitializeResultProto;
import com.google.android.icing.proto.InitializeStatsProto;
import com.google.android.icing.proto.LogSeverity;
import com.google.android.icing.proto.MaintainAnnIndexOptions;
import com.google.android.icing.proto.MaintainAnnIndexResultProto;
import com.google.android.icing.proto.NamespaceBlobStorageInfoProto;
import com.google.android.icing.proto.NamespaceStorageInfoProto;
import com.google.android.icing.proto.OptimizePrepareResultProto;
import com.google.android.icing.proto.OptimizeResultProto;
import com.google.android.icing.proto.PersistToDiskResultProto;
import com.google.android.icing.proto.PersistType;
import com.google.android.icing.proto.PropertyConfigProto;
import com.google.android.icing.proto.PropertyProto;
import com.google.android.icing.proto.PutDocumentRequest;
import com.google.android.icing.proto.PutResultProto;
import com.google.android.icing.proto.QueryStatsProto;
import com.google.android.icing.proto.ReportUsageResultProto;
import com.google.android.icing.proto.ResetResultProto;
import com.google.android.icing.proto.ResultSpecProto;
import com.google.android.icing.proto.SchemaProto;
import com.google.android.icing.proto.SchemaTypeConfigProto;
import com.google.android.icing.proto.ScoringSpecProto;
import com.google.android.icing.proto.SearchResultProto;
import com.google.android.icing.proto.SearchSpecProto;
import com.google.android.icing.proto.SetSchemaRequestProto;
import com.google.android.icing.proto.SetSchemaResultProto;
import com.google.android.icing.proto.StatusProto;
import com.google.android.icing.proto.StorageInfoProto;
import com.google.android.icing.proto.StorageInfoResultProto;
import com.google.android.icing.proto.SuggestionResponse;
import com.google.android.icing.proto.SuggestionSpecProto;
import com.google.android.icing.proto.TypePropertyMask;
import com.google.android.icing.proto.UsageReport;
import com.google.android.icing.protobuf.ByteString;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;

/**
 * Manages interaction with the native IcingSearchEngine and other components to implement AppSearch
 * functionality.
 *
 * <p>Never create two instances using the same folder.
 *
 * <p>A single instance of {@link AppSearchImpl} can support all packages and databases.
 * This is done by combining the package and database name into a unique prefix and
 * prefixing the schemas and documents stored under that owner. Schemas and documents are
 * physically saved together in {@link IcingSearchEngine}, but logically isolated:
 * <ul>
 *      <li>Rewrite SchemaType in SchemaProto by adding the package-database prefix and save into
 *          SchemaTypes set in {@link #setSchema}.
 *      <li>Rewrite namespace and SchemaType in DocumentProto by adding package-database prefix and
 *          save to namespaces set in {@link #putDocument}.
 *      <li>Remove package-database prefix when retrieving documents in {@link #getDocument} and
 *          {@link #query}.
 *      <li>Rewrite filters in {@link SearchSpecProto} to have all namespaces and schema types of
 *          the queried database when user using empty filters in {@link #query}.
 * </ul>
 *
 * <p>Methods in this class belong to two groups, the query group and the mutate group.
 * <ul>
 *     <li>All methods are going to modify global parameters and data in Icing are executed under
 *         WRITE lock to keep thread safety.
 *     <li>All methods are going to access global parameters or query data from Icing are executed
 *         under READ lock to improve query performance.
 * </ul>
 *
 * <p>This class is thread safe.
 */
@HideInPlatform
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@WorkerThread
public final class AppSearchImpl implements Closeable {
    private static final String TAG = "AppSearchImpl";

    @VisibleForTesting
    static final int CHECK_OPTIMIZE_INTERVAL = 100;

    @VisibleForTesting
    static final int PRUNE_PACKAGE_USING_FULL_SET_SCHEMA_THRESHOLD = 20;

    @VisibleForTesting
    static final PersistType.@NonNull Code DEFAULT_PERSIST_TYPE = PersistType.Code.RECOVERY_PROOF;

    /**
     * The value Icing sets {@code DocumentChangeResponseProto.deletion_cutoff_timestamp_ms} to if
     * no deletions in the requested time range are missing.
     */
    @VisibleForTesting
    static final long NO_MISSING_DELETIONS_CUTOFF_TIMESTAMP_MILLIS = Long.MIN_VALUE;

    /** A GetResultSpec that uses projection to skip all properties. */
    private static final GetResultSpecProto GET_RESULT_SPEC_NO_PROPERTIES =
            GetResultSpecProto.newBuilder().addTypePropertyMasks(
                    TypePropertyMask.newBuilder().setSchemaType(
                            GetByDocumentIdRequest.PROJECTION_SCHEMA_TYPE_WILDCARD)).build();

    private final AppSearchReadWriteLock mReadWriteLock;
    private final OptimizeStrategy mOptimizeStrategy;
    private final AppSearchConfig mConfig;
    private final File mBlobFilesDir;

    @GuardedBy("mReadWriteLock")
    @VisibleForTesting
    IcingSearchEngineInterface mIcingSearchEngineLocked;

    @NonNull private final LaunchVmFeatures mLaunchVmFeatures;

    @GuardedBy("mReadWriteLock")
    private final SchemaCache mSchemaCacheLocked = new SchemaCache();

    @GuardedBy("mReadWriteLock")
    private final NamespaceCache mNamespaceCacheLocked = new NamespaceCache();

    // Marked as volatile because a new instance may be assigned during resetLocked.
    @GuardedBy("mReadWriteLock")
    private volatile DocumentLimiter mDocumentLimiterLocked;

    // Maps packages to the set of valid nextPageTokens that the package can manipulate. A token
    // is unique and constant per query (i.e. the same token '123' is used to iterate through
    // pages of search results). The tokens themselves are generated and tracked by
    // IcingSearchEngine. IcingSearchEngine considers a token valid and won't be reused
    // until we call invalidateNextPageToken on the token.
    //
    // Note that we synchronize on itself because the nextPageToken cache is checked at
    // query-time, and queries are done in parallel with a read lock. Ideally, this would be
    // guarded by the normal mReadWriteLock.writeLock, but ReentrantReadWriteLocks can't upgrade
    // read to write locks. This lock should be acquired at the smallest scope possible.
    // mReadWriteLock is a higher-level lock, so calls shouldn't be made out
    // to any functions that grab the lock.
    @GuardedBy("mNextPageTokensLocked")
    private final Map<String, Set<Long>> mNextPageTokensLocked = new ArrayMap<>();

    private final ObserverManager mObserverManager = new ObserverManager();

    /**
     * VisibilityStore will be used in {@link #setSchema} and {@link #getSchema} to store and query
     * visibility information. But to create a {@link VisibilityStore}, it will call
     * {@link #setSchema} and {@link #getSchema} to get the visibility schema. Make it nullable to
     * avoid call it before we actually create it.
     */
    @VisibleForTesting
    @GuardedBy("mReadWriteLock")
    final @Nullable VisibilityStore mDocumentVisibilityStoreLocked;

    @VisibleForTesting
    @GuardedBy("mReadWriteLock")
    final @Nullable VisibilityStore mBlobVisibilityStoreLocked;

    @GuardedBy("mReadWriteLock")
    @ExperimentalAppSearchApi
    @Nullable AccountStore mAccountStoreLocked;

    @GuardedBy("mReadWriteLock")
    private final @Nullable VisibilityChecker mVisibilityCheckerLocked;

    /**
     * The counter to check when to call {@link #checkForOptimize}. The interval is
     * {@link #CHECK_OPTIMIZE_INTERVAL}.
     */
    private final AtomicInteger mOptimizeIntervalCount = new AtomicInteger(0);

    /**
     * The call type of the last mutation call holds the write lock. This value will be logged in
     * the following call to analysis what the on-going call have to wait for.
     */
    @BaseStats.CallType
    @GuardedBy("mReadWriteLock")
    private int mLastWriteOperationLocked;

    /**
     * The call type of the last read call that holds the read lock. This value will be logged in
     * the following call to analysis what the on-going call have to wait for.
     */
    @CallStats.CallType
    @GuardedBy("mReadWriteLock")
    private int mLastReadOrWriteOperationLocked;

    /**
     * Time in millis that the last mutation call holds the write lock. This value will be logged in
     * the following call to analysis what the on-going call have to wait for.
     */
    @GuardedBy("mReadWriteLock")
    private int mLastWriteOperationLatencyMillisLocked;

    /**
     * Time in millis that the last read call blocks both read and write operation in AppSearch.
     * This value will be logged in the following call to analysis what the on-going call have to
     * wait for.
     */
    @GuardedBy("mReadWriteLock")
    private int mLastReadOrWriteOperationLatencyMillisLocked;

    private final @Nullable RevocableFileDescriptorStore mRevocableFileDescriptorStore;

    /** Whether this instance has been closed, and therefore unusable. */
    @GuardedBy("mReadWriteLock")
    private boolean mClosedLocked = false;

    /**
     * Whether AppSearchImpl has mutated the database and needs to call {@link #persistToDisk} with
     * the required type.
     *
     * <p>Since there are some internal logic (e.g. visibility document changes) here which
     * potentially mutates the database, {@link AppSearchImpl} has to provide a public method for
     * the upper level caller to check whether flush ({@link #persistToDisk} is needed or not.
     */
    // TODO(b/417463182): this is a temporary solution. In the future we might want to consider
    //   some other better implementations, e.g. listener or return value.
    private final @NonNull AtomicReference<PersistType.Code> mNeedsPersistType =
            new AtomicReference<>(PersistType.Code.UNKNOWN);

    /**
     * Creates and initializes an instance of {@link AppSearchImpl} which writes data to the given
     * folder.
     *
     * <p>Clients can pass a {@link AppSearchLogger} here through their AppSearchSession, but it
     * can't be saved inside {@link AppSearchImpl}, because the impl will be shared by all the
     * sessions for the same package in JetPack.
     *
     * <p>Instead, logger instance needs to be passed to each individual method, like create, query
     * and putDocument.
     *
     * @param icingDir The directory where AppSearch data should be stored.
     * @param config The configuration for AppSearch.
     * @param appSearchUserPlugins Optional plugins and instrumentation builders (such as stats
     *                             collectors, visibility checkers, or a mock search engine) to
     *                             enhance or monitor the engine's behavior. If no extensions are
     *                             needed, pass {@link AppSearchUserPlugins#EMPTY}.
     * @param optimizeStrategy The strategy to use for deciding when to trigger database
     * optimization.
     * @throws AppSearchException if error occurs during initialization.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    // Functional interface parameters should be last to improve Kotlin interoperability;
    public static @NonNull AppSearchImpl create(
            @NonNull File icingDir,
            @NonNull AppSearchConfig config,
            @NonNull AppSearchUserPlugins appSearchUserPlugins,
            @NonNull OptimizeStrategy optimizeStrategy)
            throws AppSearchException {
        return new AppSearchImpl(icingDir, config, appSearchUserPlugins, optimizeStrategy);
    }

    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    private AppSearchImpl(
            @NonNull File icingDir,
            @NonNull AppSearchConfig config,
            @NonNull AppSearchUserPlugins appSearchUserPlugins,
            @NonNull OptimizeStrategy optimizeStrategy)
            throws AppSearchException {
        Preconditions.checkNotNull(icingDir);
        // This directory stores blob files. It is the same directory that Icing used to manage
        // blob files when Flags.enableAppSearchManageBlobFiles() was false. After the rollout of
        // this flag, AppSearch will continue to manage blob files in this same directory within
        // Icing's directory. The location remains unchanged to ensure that the flag does not
        // introduce any behavioral changes.
        mBlobFilesDir = new File(icingDir, "blob_dir/blob_files");
        mConfig = Preconditions.checkNotNull(config);
        mReadWriteLock = new AppSearchReadWriteLock(
                mConfig.enableUpgradableLockAndTwoStageOptimize());
        mOptimizeStrategy = Preconditions.checkNotNull(optimizeStrategy);
        Preconditions.checkNotNull(appSearchUserPlugins);
        mVisibilityCheckerLocked = appSearchUserPlugins.getVisibilityChecker();
        mRevocableFileDescriptorStore = appSearchUserPlugins.getRevocableFileDescriptorStore();
        CallStats.Builder callStatsBuilder = appSearchUserPlugins.getCallStatsBuilder();
        InitializeStats.Builder initStatsBuilder = appSearchUserPlugins.getInitStatsBuilder();
        getAndResetNeedsPersistType();

        // By default, we don't perform any retries.
        int maxInitRetries = 0;
        Map<String, VisibilityStore> visibilityStoreMap = new ArrayMap<>();
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            mLaunchVmFeatures = appSearchUserPlugins.getLaunchVmFeatures() == null
                    ? new LaunchVmFeatures() : appSearchUserPlugins.getLaunchVmFeatures();
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            // We synchronize here because we don't want to call IcingSearchEngine.initialize() more
            // than once. It's unnecessary and can be a costly operation.
            if (appSearchUserPlugins.getIcingSearchEngine() == null) {
                if (Flags.enableInitializationRetriesBeforeReset()) {
                    maxInitRetries = 2;
                }
                IcingSearchEngineOptions options = mConfig.toIcingSearchEngineOptions(
                        icingDir.getAbsolutePath(), mLaunchVmFeatures.isVmEnabled());
                LogUtil.piiTrace(TAG, "Constructing IcingSearchEngine, request", options);
                mIcingSearchEngineLocked = new IcingSearchEngine(options);
                LogUtil.piiTrace(
                        TAG,
                        "Constructing IcingSearchEngine, response",
                        ObjectsCompat.hashCode(mIcingSearchEngineLocked));
            } else {
                mIcingSearchEngineLocked = appSearchUserPlugins.getIcingSearchEngine();
                maxInitRetries = 2;
            }

            // The core initialization procedure. If any part of this fails, we bail into
            // resetLocked(), deleting all data (but hopefully allowing AppSearchImpl to come up).
            try {
                LogUtil.piiTrace(TAG, "icingSearchEngine.initialize, request");
                InitializeResultProto initializeResultProto = mIcingSearchEngineLocked.initialize();
                if (callStatsBuilder != null) {
                    callStatsBuilder
                            .addGetVmLatencyMillis(initializeResultProto.getGetVmLatencyMs())
                            .addIcingSearchEngineResponseBytes(
                                    initializeResultProto.getResponseBytes());
                }
                while (maxInitRetries > 0 && !isSuccess(initializeResultProto.getStatus())) {
                    Log.e(TAG, String.format(
                            "INIT: Initialize failed with status (%d:%s). %d retries left!",
                            initializeResultProto.getStatus().getCode().getNumber(),
                            initializeResultProto.getStatus().getMessage(), maxInitRetries));
                    --maxInitRetries;
                    initializeResultProto = mIcingSearchEngineLocked.initialize();
                    if (callStatsBuilder != null) {
                        callStatsBuilder
                                .addGetVmLatencyMillis(initializeResultProto.getGetVmLatencyMs())
                                .addIcingSearchEngineResponseBytes(
                                        initializeResultProto.getResponseBytes());
                    }
                }
                LogUtil.piiTrace(
                        TAG,
                        "icingSearchEngine.initialize, response",
                        initializeResultProto.getStatus(),
                        initializeResultProto);

                if (initStatsBuilder != null) {
                    initStatsBuilder
                            .addJavaLockAcquisitionLatencyMillis(
                                    (int) (javaLockAcquisitionEndTimeMillis
                                            - totalLatencyStartMillis))
                            .setStatusCode(
                                    statusProtoToResultCode(initializeResultProto.getStatus()))
                            // TODO(b/173532925) how to get DeSyncs value
                            .setHasDeSync(false)
                            .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                            .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled())
                            .addGetVmLatencyMillis(initializeResultProto.getGetVmLatencyMs());
                    AppSearchLoggerHelper.copyNativeStats(
                            initializeResultProto.getInitializeStats(), initStatsBuilder);
                }
                checkSuccess(initializeResultProto.getStatus());
                if (Flags.enableUseNeedsPersistTypeFromIcing()) {
                    updateNeedsPersistType(initializeResultProto.getNeedsPersistType());
                } else if (hasDatabaseStateChangedAfterInit(initializeResultProto)) {
                    updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
                }

                if (Flags.enableAppSearchManageBlobFiles() && !mBlobFilesDir.exists()
                        && !mBlobFilesDir.mkdirs()) {
                    throw new AppSearchException(AppSearchResult.RESULT_IO_ERROR,
                            "Cannot create the blob file directory: "
                                    + mBlobFilesDir.getAbsolutePath());
                }

                // Read all protos we need to construct AppSearchImpl's cache maps
                long prepareSchemaAndNamespacesLatencyStartMillis = SystemClock.elapsedRealtime();
                LogUtil.piiTrace(TAG, "getSchema, request");
                GetSchemaResultProto schemaResultProto = mIcingSearchEngineLocked.getSchema();
                if (callStatsBuilder != null) {
                    callStatsBuilder
                            .addGetVmLatencyMillis(schemaResultProto.getGetVmLatencyMs())
                            .addIcingSearchEngineResponseBytes(
                                    schemaResultProto.getResponseBytes());
                }
                // GetSchema may return NOT_FOUND if we've initialized an empty instance.
                while (maxInitRetries > 0
                        && !isCodeOneOf(schemaResultProto.getStatus(),
                        StatusProto.Code.OK, StatusProto.Code.NOT_FOUND)) {
                    Log.e(TAG, String.format(
                            "INIT: GetSchema failed with status (%d:%s). %d retries left!",
                            schemaResultProto.getStatus().getCode().getNumber(),
                            schemaResultProto.getStatus().getMessage(), maxInitRetries));
                    --maxInitRetries;
                    schemaResultProto = mIcingSearchEngineLocked.getSchema();
                    if (callStatsBuilder != null) {
                        callStatsBuilder
                                .addGetVmLatencyMillis(schemaResultProto.getGetVmLatencyMs())
                                .addIcingSearchEngineResponseBytes(
                                        schemaResultProto.getResponseBytes());
                    }
                }
                LogUtil.piiTrace(TAG, "getSchema, response", schemaResultProto.getStatus(),
                        schemaResultProto);
                checkCodeOneOf(schemaResultProto.getStatus(),
                        StatusProto.Code.OK, StatusProto.Code.NOT_FOUND);
                SchemaProto schemaProto = schemaResultProto.getSchema();

                LogUtil.piiTrace(TAG, "getStorageInfo, request");
                StorageInfoResultProto storageInfoResult =
                        mIcingSearchEngineLocked.getStorageInfo();
                if (callStatsBuilder != null) {
                    callStatsBuilder
                            .addGetVmLatencyMillis(storageInfoResult.getGetVmLatencyMs())
                            .addIcingSearchEngineResponseBytes(
                                    storageInfoResult.getResponseBytes());
                }
                while (maxInitRetries > 0 && !isSuccess(storageInfoResult.getStatus())) {
                    Log.e(TAG, String.format(
                            "INIT: GetStorageInfo failed with status (%d:%s). %d retries left!",
                            storageInfoResult.getStatus().getCode().getNumber(),
                            storageInfoResult.getStatus().getMessage(), maxInitRetries));
                    --maxInitRetries;
                    storageInfoResult = mIcingSearchEngineLocked.getStorageInfo();
                    if (callStatsBuilder != null) {
                        callStatsBuilder
                                .addGetVmLatencyMillis(storageInfoResult.getGetVmLatencyMs())
                                .addIcingSearchEngineResponseBytes(
                                        storageInfoResult.getResponseBytes());
                    }
                }
                LogUtil.piiTrace(
                        TAG,
                        "getStorageInfo, response",
                        storageInfoResult.getStatus(),
                        storageInfoResult);
                checkSuccess(storageInfoResult.getStatus());
                StorageInfoProto storageInfoProto = storageInfoResult.getStorageInfo();

                // Log the time it took to read the data that goes into the cache maps
                if (initStatsBuilder != null) {
                    // In case there is some error for getAllNamespaces, we can still
                    // set the latency for preparation.
                    // If there is no error, the value will be overridden by the actual one later.
                    initStatsBuilder
                            .setStatusCode(AppSearchResult.RESULT_OK)
                            .setPrepareSchemaAndNamespacesLatencyMillis(
                                    (int) (SystemClock.elapsedRealtime()
                                            - prepareSchemaAndNamespacesLatencyStartMillis));
                }

                // Populate schema map
                List<SchemaTypeConfigProto> schemaProtoTypesList = schemaProto.getTypesList();
                for (int i = 0; i < schemaProtoTypesList.size(); i++) {
                    SchemaTypeConfigProto schema = schemaProtoTypesList.get(i);
                    String prefixedSchemaType = schema.getSchemaType();
                    mSchemaCacheLocked.addToSchemaMap(getPrefix(prefixedSchemaType), schema);
                    if (Flags.enableSchemasWipeoutAccountPropertyPaths()) {
                        mSchemaCacheLocked.addToSchemasWipeoutAccountPropertyPaths(
                                prefixedSchemaType,
                                new ArraySet<>(schema.getAccountPropertiesList()));
                    }
                }

                // Populate schema parent-to-children map
                mSchemaCacheLocked.rebuildCache();

                // Populate namespace map
                List<NamespaceStorageInfoProto> namespaceInfos =
                        storageInfoProto.getDocumentStorageInfo().getNamespaceStorageInfoList();
                for (int i = 0; i < namespaceInfos.size(); i++) {
                    String prefixedNamespace = namespaceInfos.get(i).getNamespace();
                    mNamespaceCacheLocked.addToDocumentNamespaceMap(
                            getPrefix(prefixedNamespace), prefixedNamespace);
                }

                // Populate blob namespace map
                if (mRevocableFileDescriptorStore != null) {
                    List<NamespaceBlobStorageInfoProto> namespaceBlobStorageInfoProto =
                            storageInfoProto.getNamespaceBlobStorageInfoList();
                    for (int i = 0; i < namespaceBlobStorageInfoProto.size(); i++) {
                        String prefixedNamespace = namespaceBlobStorageInfoProto.get(
                                i).getNamespace();
                        mNamespaceCacheLocked.addToBlobNamespaceMap(
                                getPrefix(prefixedNamespace), prefixedNamespace);
                    }
                }

                // Populate document count map
                mDocumentLimiterLocked =
                        new DocumentLimiter(
                                mConfig.getDocumentCountLimitStartThreshold(),
                                mConfig.getPerPackageDocumentCountLimit(),
                                storageInfoProto.getDocumentStorageInfo()
                                        .getNamespaceStorageInfoList());

                // logging prepare_schema_and_namespaces latency
                if (initStatsBuilder != null) {
                    initStatsBuilder.setPrepareSchemaAndNamespacesLatencyMillis(
                            (int) (SystemClock.elapsedRealtime()
                                    - prepareSchemaAndNamespacesLatencyStartMillis));
                }

                // Move initialize Visibility Store in the try-catch reset block. We will
                // trigger reset if we cannot create Visibility Store properly.
                visibilityStoreMap = initializeVisibilityStore(mRevocableFileDescriptorStore,
                        initStatsBuilder, callStatsBuilder);

                if (Flags.enableSchemasWipeoutAccountPropertyPaths()) {
                    mAccountStoreLocked = AccountStore.create(icingDir);
                }

                LogUtil.piiTrace(TAG, "Init completed successfully");
            } catch (AppSearchException e) {
                // Some error. Reset and see if it fixes it.
                LogUtil.criticalError(
                        TAG, "Error initializing, attempting to reset IcingSearchEngine.", e);
                if (initStatsBuilder != null) {
                    initStatsBuilder.setStatusCode(e.getResultCode());
                }
                resetLocked(initStatsBuilder, callStatsBuilder);
                // After reset Icing, we should build and initialize VisibilityStore as well.
                visibilityStoreMap = initializeVisibilityStore(mRevocableFileDescriptorStore,
                        initStatsBuilder, callStatsBuilder);
            }
            mDocumentVisibilityStoreLocked = visibilityStoreMap.get(
                    VisibilityStore.DOCUMENT_VISIBILITY_DATABASE_NAME);
            mBlobVisibilityStoreLocked = visibilityStoreMap.get(
                    VisibilityStore.BLOB_VISIBILITY_DATABASE_NAME);
        } finally {
            mLastWriteOperationLocked = BaseStats.CALL_TYPE_INITIALIZE;
            mLastWriteOperationLatencyMillisLocked =
                    (int) (SystemClock.elapsedRealtime() - javaLockAcquisitionEndTimeMillis);
            mLastReadOrWriteOperationLocked = mLastWriteOperationLocked;
            mLastReadOrWriteOperationLatencyMillisLocked = mLastWriteOperationLatencyMillisLocked;
            mReadWriteLock.writeLock().unlock();
        }
    }

    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    private Map<String, VisibilityStore> initializeVisibilityStore(
            @Nullable RevocableFileDescriptorStore revocableFileDescriptorStore,
            InitializeStats.@Nullable Builder initStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long prepareVisibilityStoreLatencyStartMillis = SystemClock.elapsedRealtime();
        Map<String, VisibilityStore> visibilityStoreMap = new ArrayMap<>();
        visibilityStoreMap.put(VisibilityStore.DOCUMENT_VISIBILITY_DATABASE_NAME,
                VisibilityStore.createDocumentVisibilityStore(this, callStatsBuilder));
        VisibilityStore blobVisibilityStore = null;
        if (revocableFileDescriptorStore != null) {
            blobVisibilityStore = VisibilityStore.createBlobVisibilityStore(
                    this, callStatsBuilder);
        }
        visibilityStoreMap.put(VisibilityStore.BLOB_VISIBILITY_DATABASE_NAME, blobVisibilityStore);
        long prepareVisibilityStoreLatencyEndMillis = SystemClock.elapsedRealtime();
        if (initStatsBuilder != null) {
            initStatsBuilder.setPrepareVisibilityStoreLatencyMillis((int)
                    (prepareVisibilityStoreLatencyEndMillis
                            - prepareVisibilityStoreLatencyStartMillis));
        }
        return visibilityStoreMap;
    }

    @GuardedBy("mReadWriteLock")
    private void throwIfClosedLocked() {
        if (mClosedLocked) {
            throw new IllegalStateException("Trying to use a closed AppSearchImpl instance.");
        }
    }

    /**
     * Persists data to disk and closes the instance.
     *
     * <p>This instance is no longer usable after it's been closed. Call {@link #create} to
     * create a new, usable instance.
     */
    @Override
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void close() {
        mReadWriteLock.writeLock().lock();
        try {
            if (mClosedLocked) {
                return;
            }
            persistToDisk(/*callingPackageName=*/null, BaseStats.INTERNAL_CALL_TYPE_CLOSE,
                    PersistType.Code.FULL, /*logger=*/null, /*callStatsBuilder=*/null);
            LogUtil.piiTrace(TAG, "icingSearchEngine.close, request");
            mIcingSearchEngineLocked.close();
            LogUtil.piiTrace(TAG, "icingSearchEngine.close, response");
            if (mRevocableFileDescriptorStore != null) {
                mRevocableFileDescriptorStore.revokeAll();
            }
            mClosedLocked = true;
        } catch (AppSearchException | IOException e) {
            Log.w(TAG, "Error when closing AppSearchImpl.", e);
        } finally {
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Returns the instance of AppSearchConfig used by this instance of AppSearchImpl.
     */
    public @NonNull AppSearchConfig getConfig() {
        return mConfig;
    }

    /** Returns whether pVM is enabled in this AppSearchImpl instance. */
    public boolean isVmEnabled() {
        return mLaunchVmFeatures.isVmEnabled();
    }

    /** Returns whether Ai Seal is enabled in this AppSearchImpl instance. */
    public boolean isAiSealEnabled() {
        return mLaunchVmFeatures.isAiSealEnabled();
    }

    public boolean enableEarlySetSchemaExit() {
        // isAiSealEnabled will only be true if isVmEnabled is true, only verify isVmEnabled should
        // be sufficient.
        return Flags.enableEarlySetSchemaExit() || isVmEnabled();
    }

    /** Atomic method to set a new icing search engine and return the previous engine. */
    @GuardedBy("mReadWriteLock")
    public @NonNull IcingSearchEngineInterface swapIcingSearchEngineLocked(
            @NonNull IcingSearchEngineInterface icingSearchEngineLocked, boolean isVm1Enabled) {
        Objects.requireNonNull(icingSearchEngineLocked);
        mReadWriteLock.writeLock().lock();
        try {
            IcingSearchEngineInterface previousIcingSearchEngine = mIcingSearchEngineLocked;
            mIcingSearchEngineLocked = icingSearchEngineLocked;
            mLaunchVmFeatures.setVmEnabled(isVm1Enabled);
            return previousIcingSearchEngine;
        } finally {
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Gets the flush type that AppSearch data needs, and resets it atomically.
     *
     * <p>The caller should call this method after any write APIs, and invoke {@link #persistToDisk}
     * or schedule a background job for it according to the type.
     */
    @CanIgnoreReturnValue
    public PersistType.@NonNull Code getAndResetNeedsPersistType() {
        return mNeedsPersistType.getAndSet(PersistType.Code.UNKNOWN);
    }

    /** Updates the flush type if the new type has stronger flush level than the current one. */
    @VisibleForTesting
    void updateNeedsPersistType(PersistType.@NonNull Code newPersistType) {
        mNeedsPersistType.updateAndGet(currPersistType -> {
            int currLevel = getPersistTypeLevel(currPersistType);
            int newLevel = getPersistTypeLevel(newPersistType);
            return currLevel > newLevel ? currPersistType : newPersistType;
        });
    }

    /**
     * Clears all data from the current icing instance and close this AppSearchImpl instance. The
     * caller must not use this AppSearchImpl instance anymore.
     *
     * <p>The following actions are taken:
     * <ul>
     *     <li>Reset all Icing internal members.
     *     <li>Delete Icing directory.
     *     <li>Close AppSearchImpl.
     * </ul>
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void clearAndDestroy() {
        mReadWriteLock.writeLock().lock();
        try {
            throwIfClosedLocked();
            if (mRevocableFileDescriptorStore != null) {
                mRevocableFileDescriptorStore.revokeAll();
            }
            ResetResultProto unused = mIcingSearchEngineLocked.clearAndDestroy();
            getAndResetNeedsPersistType();
            mClosedLocked = true;
        } catch (IOException e) {
            Log.w(TAG, "Error when clearAndDestroy AppSearchImpl.", e);
        } finally {
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Updates the AppSearch schema for this app.
     *
     * <p>This method belongs to mutate group.
     *
     * @param packageName                 The package name that owns the schemas.
     * @param databaseName                The name of the database where this schema lives.
     * @param schemas                     Schemas to set for this app.
     * @param visibilityConfigs           {@link InternalVisibilityConfig}s that contain all
     *                                    visibility setting information for those schemas
     *                                    has user custom settings. Other schemas in the list
     *                                    that don't has a {@link InternalVisibilityConfig}
     *                                    will be treated as having the default visibility,
     *                                    which is accessible by the system and no other packages.
     * @param accountPropertyPaths        A map from Schema Type names to a Set of  property paths
     *                                    within that schema. The property paths must refer to
     *                                    properties that are of the
     *                                    {@link androidx.appsearch.app.AppSearchAccount}.
     * @param forceOverride               Whether to force-apply the schema even if it is
     *                                    incompatible. Documents
     *                                    which do not comply with the new schema will be deleted.
     * @param version                     The overall version number of the request.
     * @param callingUid                  Operating system UID of the caller.
     * @param setSchemaStatsBuilder       Builder for {@link SetSchemaStats} to hold stats for
     *                                    setSchema
     * @param callStatsBuilder            Builder for {@link CallStats} to hold stats for the call
     * @return A success {@link InternalSetSchemaResponse} with a {@link SetSchemaResponse}. Or a
     * failed {@link InternalSetSchemaResponse} if this call contains incompatible change. The
     * {@link SetSchemaResponse} in the failed {@link InternalSetSchemaResponse} contains which type
     * is incompatible. You need to check the status by
     * {@link InternalSetSchemaResponse#isSuccess()}.
     *
     * @throws AppSearchException On IcingSearchEngine error. If the status code is
     *                            FAILED_PRECONDITION for the incompatible change, the
     *                            exception will be converted to the SetSchemaResponse.
     */
    // TODO(b/413089233) refactor this method to take SetSchemaRequest to reduce the number of input
    //  params.
    public @NonNull InternalSetSchemaResponse setSchema(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull List<AppSearchSchema> schemas,
            @NonNull List<InternalVisibilityConfig> visibilityConfigs,
            @NonNull Map<String, Set<String>> accountPropertyPaths,
            boolean forceOverride,
            int version,
            int callingUid,
            SetSchemaStats.@Nullable Builder setSchemaStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            if (setSchemaStatsBuilder != null) {
                setSchemaStatsBuilder.addJavaLockAcquisitionLatencyMillis(
                                (int) (javaLockAcquisitionEndTimeMillis
                                        - totalLatencyStartMillis))
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked)
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled());
            }

            List<String> pccSchemasToWipeUnprefixed = new ArrayList<>();
            Pair<InternalSetSchemaResponse, SetSchemaResultProto> wipeResult = null;
            if (Flags.enablePccDataEncapsulation()
                    && callingUid != InternalVisibilityConfig.INVALID_UID) {
                visibilityConfigs = new ArrayList<>(visibilityConfigs);
                PccEncapsulationUtil.updateSetSchemaVisibilityConfigs(
                        callingUid, schemas, visibilityConfigs);
                pccSchemasToWipeUnprefixed =
                        PccEncapsulationUtil.calculatePccSchemasToWipe(
                                mDocumentVisibilityStoreLocked,
                                mVisibilityCheckerLocked,
                                packageName,
                                databaseName,
                                callingUid,
                                schemas);
                if (!pccSchemasToWipeUnprefixed.isEmpty()) {
                    // Need to wipe existing PCC documents for schemas being downgraded to non-PCC.
                    // This requires forceOverride = true.
                    if (!forceOverride) {
                        if (setSchemaStatsBuilder != null) {
                            setSchemaStatsBuilder
                                    .setStatusCode(AppSearchResult.RESULT_SECURITY_ERROR)
                                    .setBackwardsIncompatibleTypeChangeCount(
                                            pccSchemasToWipeUnprefixed.size())
                                    .setPccToNonPccTypesCount(pccSchemasToWipeUnprefixed.size());
                        }
                        SetSchemaResponse.Builder responseBuilder =
                                new SetSchemaResponse.Builder();
                        for (int i = 0; i < pccSchemasToWipeUnprefixed.size(); i++) {
                            responseBuilder.addIncompatibleType(pccSchemasToWipeUnprefixed.get(i));
                        }
                        SetSchemaResponse setSchemaResponse = responseBuilder.build();
                        String errorMessage =
                                "Cannot modify PCC-written schema(s) from a non-PCC caller "
                                        + "without forceOverride=true: "
                                        + pccSchemasToWipeUnprefixed;
                        return newFailedSetSchemaResponse(setSchemaResponse, errorMessage);
                    }

                    long pccSchemaDowngradeWipeStartTimeMillis = SystemClock.elapsedRealtime();
                    Log.i(TAG,
                            "Wiping existing documents for PCC schema(s) before applying non-PCC "
                                    + "schema update: " + pccSchemasToWipeUnprefixed);
                    // Omit the downgraded PCC schemas in an intermediate forceOverride=true
                    // setSchema call so that Icing wipes those schema types and their documents
                    List<AppSearchSchema> compatibleSchemas = new ArrayList<>(schemas.size());
                    for (int i = 0; i < schemas.size(); i++) {
                        AppSearchSchema schema = schemas.get(i);
                        if (!pccSchemasToWipeUnprefixed.contains(schema.getSchemaType())) {
                            compatibleSchemas.add(schema);
                        }
                    }
                    wipeResult =
                            doSetSchemaNoChangeNotificationLocked(
                                    packageName,
                                    databaseName,
                                    compatibleSchemas,
                                    /* visibilityConfigs= */ Collections.emptyList(),
                                    /* accountPropertyPaths= */ Collections.emptyMap(),
                                    /* forceOverride= */ true,
                                    /* version= */ 0,
                                    /* setSchemaStatsBuilder= */ null,
                                    /* callStatsBuilder= */ null);
                    long pccSchemaDowngradeWipeEndTimeMillis = SystemClock.elapsedRealtime();
                    if (setSchemaStatsBuilder != null) {
                        setSchemaStatsBuilder.setPccSchemaDowngradeWipeLatencyMillis(
                                (int) (pccSchemaDowngradeWipeEndTimeMillis
                                        - pccSchemaDowngradeWipeStartTimeMillis));
                    }
                    if (!wipeResult.first.isSuccess()) {
                        return wipeResult.first;
                    }
                }
            }

            Pair<InternalSetSchemaResponse, SetSchemaResultProto> setSchemaResultPair;
            if (mObserverManager.isPackageObserved(packageName)) {
                setSchemaResultPair =
                        doSetSchemaWithChangeNotificationNoGetSchemaLocked(
                                packageName,
                                databaseName,
                                schemas,
                                visibilityConfigs,
                                accountPropertyPaths,
                                forceOverride,
                                version,
                                setSchemaStatsBuilder,
                                callStatsBuilder);
            } else {
                setSchemaResultPair =
                        doSetSchemaNoChangeNotificationLocked(
                                packageName,
                                databaseName,
                                schemas,
                                visibilityConfigs,
                                accountPropertyPaths,
                                forceOverride,
                                version,
                                setSchemaStatsBuilder,
                                callStatsBuilder);
            }

            InternalSetSchemaResponse internalSetSchemaResponse = setSchemaResultPair.first;
            if (internalSetSchemaResponse.isSuccess() && wipeResult != null) {
                // Update stats and responses to track any pcc -> non-pcc downgrades
                // Downgraded schemas were removed in the previous setSchema call in when wiping
                // documents and so will be counted as new types here. Instead these should be
                // counted as be counted as incompatible types
                if (setSchemaStatsBuilder != null) {
                    SetSchemaResultProto setSchemaResultProto = setSchemaResultPair.second;
                    int pccToNonPccDowngradeCount = pccSchemasToWipeUnprefixed.size();
                    setSchemaStatsBuilder
                            .setNewTypeCount(
                                    setSchemaResultProto.getNewSchemaTypesCount()
                                            - pccToNonPccDowngradeCount)
                            .setBackwardsIncompatibleTypeChangeCount(
                                    setSchemaResultProto.getIncompatibleSchemaTypesCount()
                                            + pccToNonPccDowngradeCount)
                            .setPccToNonPccTypesCount(pccToNonPccDowngradeCount)
                            .setDeletedDocumentCount(setSchemaResultProto.getDeletedDocumentCount()
                                    + wipeResult.second.getDeletedDocumentCount());
                }
                SetSchemaResponse mergedResponse =
                        new SetSchemaResponse.Builder(
                                internalSetSchemaResponse.getSetSchemaResponse())
                                .addIncompatibleTypes(pccSchemasToWipeUnprefixed)
                                .build();
                internalSetSchemaResponse = newSuccessfulSetSchemaResponse(mergedResponse);
            }
            return internalSetSchemaResponse;
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_SET_SCHEMA,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Updates the AppSearch schema for this app and dispatches change notifications, without
     * calling the getSchema API.
     *
     * @see #setSchema
     * @see #doSetSchemaNoChangeNotificationLocked
     */
    @GuardedBy("mReadWriteLock")
    private @NonNull Pair<InternalSetSchemaResponse, SetSchemaResultProto>
    doSetSchemaWithChangeNotificationNoGetSchemaLocked(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull List<AppSearchSchema> schemas,
            @NonNull List<InternalVisibilityConfig> visibilityConfigs,
            @NonNull Map<String, Set<String>> accountPropertyPaths,
            boolean forceOverride,
            int version,
            SetSchemaStats.@Nullable Builder setSchemaStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        // Get the old schema map and cache the listening packages for the database
        long getOldSchemaObserverStartTimeMillis = SystemClock.elapsedRealtime();
        Set<String> oldPrefixedTypesForPrefix = mSchemaCacheLocked.getSchemaMapForPrefix(
                createPrefix(packageName, databaseName)).keySet();
        Map<String, Set<String>> oldSchemaNameToVisibleListeningPackage =
                new ArrayMap<>(oldPrefixedTypesForPrefix.size());
        for (String prefixedTypeName : oldPrefixedTypesForPrefix) {
            String unprefixedTypeName = removePrefix(prefixedTypeName);
            oldSchemaNameToVisibleListeningPackage.put(
                    unprefixedTypeName,
                    mObserverManager.getObserversForSchemaType(
                            packageName,
                            databaseName,
                            unprefixedTypeName,
                            mDocumentVisibilityStoreLocked,
                            mVisibilityCheckerLocked));
        }
        int getOldSchemaObserverLatencyMillis =
                (int) (SystemClock.elapsedRealtime() - getOldSchemaObserverStartTimeMillis);

        // Apply the new schema
        Pair<InternalSetSchemaResponse, SetSchemaResultProto> setSchemaResponsePair =
                doSetSchemaNoChangeNotificationLocked(
                        packageName,
                        databaseName,
                        schemas,
                        visibilityConfigs,
                        accountPropertyPaths,
                        forceOverride,
                        version,
                        setSchemaStatsBuilder,
                        callStatsBuilder);

        // This check is needed wherever setSchema is called to detect soft errors which do not
        // throw an exception but also prevent the schema from actually being applied.
        if (!setSchemaResponsePair.first.isSuccess()) {
            return setSchemaResponsePair;
        }

        long getNewSchemaObserverStartTimeMillis = SystemClock.elapsedRealtime();
        // Maps unprefixed schema name to the set of listening packages that have visibility into
        // that type under the new schema.
        Map<String, Set<String>> requestSchemaNameToVisibleListeningPackage =
                new ArrayMap<>(schemas.size());
        Set<String> requestUnprefixedSchemaNames = new ArraySet<>();
        for (AppSearchSchema requestSchemaType : schemas) {
            String requestSchemaName = requestSchemaType.getSchemaType();
            requestUnprefixedSchemaNames.add(requestSchemaName);
            requestSchemaNameToVisibleListeningPackage.put(
                    requestSchemaName,
                    mObserverManager.getObserversForSchemaType(
                            packageName,
                            databaseName,
                            requestSchemaName,
                            mDocumentVisibilityStoreLocked,
                            mVisibilityCheckerLocked));
        }
        long getNewSchemaObserverEndTimeMillis = SystemClock.elapsedRealtime();
        if (setSchemaStatsBuilder != null) {
            setSchemaStatsBuilder.setGetObserverLatencyMillis(
                    getOldSchemaObserverLatencyMillis
                            + (int)
                            (getNewSchemaObserverEndTimeMillis
                                    - getNewSchemaObserverStartTimeMillis));
        }

        long preparingChangeNotificationStartTimeMillis = SystemClock.elapsedRealtime();
        SetSchemaResultProto setSchemaResultProto = setSchemaResponsePair.second;
        // Send notifications for all old listeners of deleted types
        sendDeletedTypeNotificationsLocked(packageName, databaseName,
                setSchemaResultProto.getDeletedSchemaTypesList(),
                oldSchemaNameToVisibleListeningPackage);

        // Send notifications for types in the request schema.
        sendRequestSchemaTypesNotificationsLocked(packageName, databaseName, setSchemaResultProto,
                requestUnprefixedSchemaNames, oldSchemaNameToVisibleListeningPackage,
                requestSchemaNameToVisibleListeningPackage);

        if (setSchemaStatsBuilder != null) {
            setSchemaStatsBuilder.setPreparingChangeNotificationLatencyMillis(
                    (int) (SystemClock.elapsedRealtime()
                            - preparingChangeNotificationStartTimeMillis));
        }

        return setSchemaResponsePair;
    }

    /**
     * Schedule observer notifications for schema types that have been deleted.
     *
     * @param targetPackageName     The package of the deleted types.
     * @param databaseName          The database of the deleted types.
     * @param prefixedDeletedTypes  A list of prefixed deleted schema type names.
     * @param unprefixedSchemaNameToObserversMap A map from unprefixed schema type names to
     *                     the set of observer package names that should be notified.
     */
    private void sendDeletedTypeNotificationsLocked(String targetPackageName, String databaseName,
            List<String> prefixedDeletedTypes,
            Map<String, Set<String>> unprefixedSchemaNameToObserversMap) throws AppSearchException {
        for (int i = 0; i < prefixedDeletedTypes.size(); ++i) {
            String deletedType = removePrefix(prefixedDeletedTypes.get(i));
            Set<String> visibleListeners = unprefixedSchemaNameToObserversMap.get(deletedType);
            if (visibleListeners != null) {
                for (String listeningPackageName : visibleListeners) {
                    mObserverManager.onSchemaChange(listeningPackageName, targetPackageName,
                            databaseName, deletedType);
                }
            }
        }
    }

    /**
     * Schedule observer notifications for schema types in the request schema. Notifications are
     * scheduled for a type if:
     *   1. The type is either a new type, or its definition has changed from before.
     *   2. There is a change in the type's visibility from its old visibility for the observer.
     *
     * @param targetPackageName             The package of the deleted types.
     * @param databaseName                  The database of the deleted types.
     * @param setSchemaResultProto          Result proto from the set schema request
     * @param unprefixedRequestSchemaNames  Set of unprefixed schema type names for the set
     *                                      schema request
     * @param unprefixedPriorSchemaNameToObserversMap   A map from the prior unprefixed schema type
     *       names to the set of observer package names that should be notified.
     * @param unprefixedRequestSchemaNameToObserversMap A map from the request's unprefixed
     *       schema type names to the set of observer package names that should be notified.
     */
    private void sendRequestSchemaTypesNotificationsLocked(
            String targetPackageName, String databaseName,
            SetSchemaResultProto setSchemaResultProto,
            Set<String> unprefixedRequestSchemaNames,
            Map<String, Set<String>> unprefixedPriorSchemaNameToObserversMap,
            Map<String, Set<String>> unprefixedRequestSchemaNameToObserversMap)
            throws AppSearchException {
        // Get new or changed types from the setSchemaResultProto
        Set<String> unprefixedNewAndChangedTypes = new ArraySet<>();
        addUnprefixedTypeNames(
                setSchemaResultProto.getNewSchemaTypesList(),
                unprefixedNewAndChangedTypes);
        addUnprefixedTypeNames(
                setSchemaResultProto.getIncompatibleSchemaTypesList(),
                unprefixedNewAndChangedTypes);
        addUnprefixedTypeNames(
                setSchemaResultProto.getFullyCompatibleChangedSchemaTypesList(),
                unprefixedNewAndChangedTypes);
        addUnprefixedTypeNames(
                setSchemaResultProto.getIndexIncompatibleChangedSchemaTypesList(),
                unprefixedNewAndChangedTypes);
        addUnprefixedTypeNames(
                setSchemaResultProto.getJoinIncompatibleChangedSchemaTypesList(),
                unprefixedNewAndChangedTypes);

        // Iterate through each type in the request schema and send notifications
        for (String schemaName : unprefixedRequestSchemaNames) {
            Set<String> priorVisibleListeners =
                    unprefixedPriorSchemaNameToObserversMap.get(schemaName);
            Set<String> requestVisibleListeners =
                    unprefixedRequestSchemaNameToObserversMap.get(schemaName);

            // Iterate through each observer in the prior and current listeners and consider its
            // view of the type to send notifications
            if (priorVisibleListeners != null) {
                for (String priorListeningPackage : priorVisibleListeners) {
                    if (requestVisibleListeners != null
                            && requestVisibleListeners.contains(priorListeningPackage)
                            && !unprefixedNewAndChangedTypes.contains(schemaName)) {
                        // Neither the listener's view nor the type itself has changed -- no need to
                        // notify
                        continue;
                    }
                    mObserverManager.onSchemaChange(priorListeningPackage, targetPackageName,
                            databaseName, schemaName);
                }
            }

            if (requestVisibleListeners != null) {
                for (String currentListeningPackage : requestVisibleListeners) {
                    // At this point we only need to notify if the listener is not a visible
                    // listener prior to the request.
                    // For other scenarios, we've already checked and notified above while
                    // notifying prior listeners.
                    if (priorVisibleListeners == null
                            || !priorVisibleListeners.contains(currentListeningPackage)) {
                        mObserverManager.onSchemaChange(currentListeningPackage, targetPackageName,
                                databaseName, schemaName);
                    }
                }
            }
        }
    }

    /**
     * Extracts unprefixed type names from a list of prefixed type names and adds them to the
     * given set.
     */
    private void addUnprefixedTypeNames(List<String> prefixedTypes, Set<String> unprefixedTypeSet)
            throws AppSearchException {
        for (int i = 0; i < prefixedTypes.size(); ++i) {
            unprefixedTypeSet.add(removePrefix(prefixedTypes.get(i)));
        }
    }

    /**
     * Updates the AppSearch schema for this app, without dispatching change notifications.
     *
     * <p>This method can be used only when no one is observing {@code packageName}.
     *
     * @see #setSchema
     */
    @GuardedBy("mReadWriteLock")
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    private @NonNull Pair<InternalSetSchemaResponse, SetSchemaResultProto>
    doSetSchemaNoChangeNotificationLocked(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull List<AppSearchSchema> schemas,
            @NonNull List<InternalVisibilityConfig> visibilityConfigs,
            @NonNull Map<String, Set<String>> accountPropertyPaths,
            boolean forceOverride,
            int version,
            SetSchemaStats.@Nullable Builder setSchemaStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long rewriteSchemaStartTimeMillis = SystemClock.elapsedRealtime();
        String prefix = createPrefix(packageName, databaseName);
        SchemaProto.Builder newSchemaBuilder = SchemaProto.newBuilder();
        for (int i = 0; i < schemas.size(); i++) {
            AppSearchSchema schema = schemas.get(i);
            SchemaTypeConfigProto schemaTypeProto = SchemaToProtoConverter
                    .toSchemaTypeConfigProto(schema,
                            accountPropertyPaths.get(schema.getSchemaType()), version);
            newSchemaBuilder.addTypes(schemaTypeProto);
        }
        if (mAccountStoreLocked != null) {
            for (Map.Entry<String, Set<String>> entry : accountPropertyPaths.entrySet()) {
                mSchemaCacheLocked.addToSchemasWipeoutAccountPropertyPaths(
                        prefix + entry.getKey(), entry.getValue());
            }
        }

        Set<String> deletedPrefixedTypes;
        Map<String, SchemaTypeConfigProto> rewrittenPrefixedTypes;
        SetSchemaResultProto setSchemaResultProto;

        long rewriteSchemaEndTimeMillis;
        long nativeLatencyStartTimeMillis = SystemClock.elapsedRealtime();
        boolean containsSchemaChange = true;  // Presumed true, by default.
        // Rewrite and apply schema
        rewrittenPrefixedTypes = getRewrittenPrefixedTypes(prefix,
                newSchemaBuilder.build());
        rewriteSchemaEndTimeMillis = SystemClock.elapsedRealtime();

        if (enableEarlySetSchemaExit()) {
            containsSchemaChange =
                    doesSchemaContainChangeLocked(prefix, rewrittenPrefixedTypes);
        }
        if (containsSchemaChange) {
            SchemaProto finalSchema =
                    SchemaProto.newBuilder().addAllTypes(
                            rewrittenPrefixedTypes.values()).build();
            SetSchemaRequestProto setSchemaRequestProto =
                    SetSchemaRequestProto.newBuilder()
                            .setSchema(finalSchema)
                            .setDatabase(prefix)
                            .setIgnoreErrorsAndDeleteDocuments(forceOverride)
                            .build();
            LogUtil.piiTrace(
                    TAG, "setSchema, request", finalSchema.getTypesCount(),
                    setSchemaRequestProto);
            setSchemaResultProto =
                    mIcingSearchEngineLocked.setSchemaWithRequestProto(setSchemaRequestProto);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(setSchemaResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                setSchemaResultProto.getRequestBytes())
                        .addIcingSearchEngineResponseBytes(
                                setSchemaResultProto.getResponseBytes());
            }
            deletedPrefixedTypes =
                    new ArraySet<>(setSchemaResultProto.getDeletedSchemaTypesList());
        } else {
            // Schema was a no-op. Skip interaction with Icing.
            setSchemaResultProto =
                    SetSchemaResultProto.newBuilder()
                            .setStatus(StatusProto.newBuilder().setCode(StatusProto.Code.OK))
                            .build();
            deletedPrefixedTypes = Collections.emptySet();
        }
        LogUtil.piiTrace(
                TAG, "setSchema, response", setSchemaResultProto.getStatus(), setSchemaResultProto);
        long nativeLatencyEndTimeMillis = SystemClock.elapsedRealtime();

        // Populate logging stats
        if (setSchemaStatsBuilder != null) {
            setSchemaStatsBuilder.setRewriteSchemaLatencyMillis(
                    (int) (rewriteSchemaEndTimeMillis - rewriteSchemaStartTimeMillis));
            setSchemaStatsBuilder
                    .setTotalNativeLatencyMillis(
                            (int) (nativeLatencyEndTimeMillis - nativeLatencyStartTimeMillis))
                    .setStatusCode(statusProtoToResultCode(
                            setSchemaResultProto.getStatus()))
                    .setSkippedIcingInteraction(!containsSchemaChange);
            AppSearchLoggerHelper.copyNativeStats(setSchemaResultProto,
                    setSchemaStatsBuilder);
        }

        boolean isFailedPrecondition = setSchemaResultProto.getStatus().getCode()
                == StatusProto.Code.FAILED_PRECONDITION;
        // Determine whether it succeeded.
        try {
            checkSuccess(setSchemaResultProto.getStatus());
            if (Flags.enableUseNeedsPersistTypeFromIcing()) {
                updateNeedsPersistType(setSchemaResultProto.getNeedsPersistType());
            } else if (setSchemaResultProto.getNewSchemaTypesCount() > 0
                    || setSchemaResultProto.getDeletedSchemaTypesCount() > 0
                    || setSchemaResultProto.getIncompatibleSchemaTypesCount() > 0
                    || setSchemaResultProto.getDeletedDocumentCount() > 0
                    || setSchemaResultProto.getScorablePropertyIncompatibleChangedSchemaTypesCount()
                            > 0
                    || setSchemaResultProto.getHasTermIndexRestored()
                    || setSchemaResultProto.getHasIntegerIndexRestored()
                    || setSchemaResultProto.getHasQualifiedIdJoinIndexRestored()
                    || setSchemaResultProto.getHasEmbeddingIndexRestored()) {
                updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            }
        } catch (AppSearchException e) {
            // Swallow the exception for the incompatible change case. We will generate a failed
            // InternalSetSchemaResponse for this case.
            int deletedTypes = setSchemaResultProto.getDeletedSchemaTypesCount();
            int incompatibleTypes = setSchemaResultProto.getIncompatibleSchemaTypesCount();
            boolean isIncompatible = deletedTypes > 0 || incompatibleTypes > 0;
            if (isFailedPrecondition && !forceOverride  && isIncompatible) {
                SetSchemaResponse setSchemaResponse = SetSchemaResponseToProtoConverter
                        .toSetSchemaResponse(setSchemaResultProto, prefix);
                String errorMessage = "Schema is incompatible."
                        + "\n  Deleted types: " + setSchemaResponse.getDeletedTypes()
                        + "\n  Incompatible types: " + setSchemaResponse.getIncompatibleTypes();
                return new Pair<>(newFailedSetSchemaResponse(setSchemaResponse, errorMessage),
                        setSchemaResultProto);
            } else {
                throw e;
            }
        }

        long saveVisibilitySettingStartTimeMillis = SystemClock.elapsedRealtime();
        if (containsSchemaChange) {
            // Update derived data structures.
            for (SchemaTypeConfigProto schemaTypeConfigProto : rewrittenPrefixedTypes.values()) {
                mSchemaCacheLocked.addToSchemaMap(prefix, schemaTypeConfigProto);
            }

            for (String schemaType : deletedPrefixedTypes) {
                mSchemaCacheLocked.removeFromSchemaMap(prefix, schemaType);
            }

            mSchemaCacheLocked.rebuildCacheForPrefix(prefix);
        }

        // Since the constructor of VisibilityStore will set schema. Avoid call visibility
        // store before we have already created it.
        if (mDocumentVisibilityStoreLocked != null) {
            // Add prefix to all visibility documents.
            // Find out which Visibility document is deleted or changed to all-default settings.
            // We need to remove them from Visibility Store.
            Set<String> deprecatedVisibilityDocuments = new ArraySet<>(
                    rewrittenPrefixedTypes.keySet());
            List<InternalVisibilityConfig> prefixedVisibilityConfigs = rewriteVisibilityConfigs(
                    prefix, visibilityConfigs, deprecatedVisibilityDocuments);
            // Now deprecatedVisibilityDocuments contains those existing schemas that has
            // all-default visibility settings, add deleted schemas. That's all we need to
            // remove.
            deprecatedVisibilityDocuments.addAll(deletedPrefixedTypes);
            mDocumentVisibilityStoreLocked.removeVisibility(
                    deprecatedVisibilityDocuments, callStatsBuilder);
            mDocumentVisibilityStoreLocked.setVisibility(prefixedVisibilityConfigs,
                    callStatsBuilder);
        }
        long saveVisibilitySettingEndTimeMillis = SystemClock.elapsedRealtime();
        if (setSchemaStatsBuilder != null) {
            setSchemaStatsBuilder.setVisibilitySettingLatencyMillis(
                    (int) (saveVisibilitySettingEndTimeMillis
                            - saveVisibilitySettingStartTimeMillis));
        }

        long convertToResponseStartTimeMillis = SystemClock.elapsedRealtime();
        InternalSetSchemaResponse setSchemaResponse = newSuccessfulSetSchemaResponse(
                SetSchemaResponseToProtoConverter
                        .toSetSchemaResponse(setSchemaResultProto, prefix));
        long convertToResponseEndTimeMillis = SystemClock.elapsedRealtime();
        if (setSchemaStatsBuilder != null) {
            setSchemaStatsBuilder.setConvertToResponseLatencyMillis(
                    (int) (convertToResponseEndTimeMillis
                            - convertToResponseStartTimeMillis));
        }
        return new Pair<>(setSchemaResponse, setSchemaResultProto);
    }

    private boolean doesSchemaContainChangeLocked(
            @NonNull String prefix,
            @NonNull Map<String, SchemaTypeConfigProto> rewrittenPrefixedTypes) {
        // RewrittenPrefixedTypes maps from prefixed schema type to SchemaTypeConfigProto.
        Map<String, SchemaTypeConfigProto> previousTypes =
                mSchemaCacheLocked.getSchemaMapForPrefix(prefix);
        if (previousTypes.size() != rewrittenPrefixedTypes.size()) {
            return true;  // A type was added or deleted.
        }
        Set<String> previousTypeNames = new ArraySet<>(previousTypes.keySet());
        for (SchemaTypeConfigProto typeConfig : rewrittenPrefixedTypes.values()) {
            SchemaTypeConfigProto oldTypeConfig = previousTypes.get(typeConfig.getSchemaType());
            if (oldTypeConfig == null || !typeConfig.equals(oldTypeConfig)) {
                return true;  // Type definition has changed in some way. Let Icing sort out how.
            }
            previousTypeNames.remove(typeConfig.getSchemaType());
        }
        return !previousTypeNames.isEmpty();  // A type was deleted.
    }

    /**
     * Retrieves the AppSearch schema for this package name, database.
     *
     * <p>This method belongs to query group.
     *
     * @param packageName  Package that owns the requested {@link AppSearchSchema} instances.
     * @param databaseName Database that owns the requested {@link AppSearchSchema} instances.
     * @param callerAccess Visibility access info of the calling app
     * @throws AppSearchException on IcingSearchEngine error.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public @NonNull GetSchemaResponse getSchema(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull CallerAccess callerAccess,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            throwIfClosedLocked();

            // Get the schema from IcingLib. The schema that is retrieved would only contain
            // schema types corresponding to the package-database prefix.
            SchemaProto icingSchema;
            String prefix = createPrefix(packageName, databaseName);
            icingSchema = getSchemaProtoForPrefixLocked(prefix);
            GetSchemaResponse.Builder responseBuilder = new GetSchemaResponse.Builder();
            for (int i = 0; i < icingSchema.getTypesCount(); i++) {
                // Check that this type belongs to the requested app and that the caller has
                // access to it.
                SchemaTypeConfigProto typeConfig = icingSchema.getTypes(i);
                String prefixedSchemaType = typeConfig.getSchemaType();
                String typePrefix = getPrefix(prefixedSchemaType);
                if (!prefix.equals(typePrefix)) {
                    // TODO: Remove this unnecessary check once
                    //  enableDatabaseScopedSchemaOperations is rolled out.
                    // This schema type doesn't belong to the database we're querying for.
                    continue;
                }
                if (!VisibilityUtil.isSchemaSearchableByCaller(
                        callerAccess,
                        packageName,
                        prefixedSchemaType,
                        mDocumentVisibilityStoreLocked,
                        mVisibilityCheckerLocked)) {
                    // Caller doesn't have access to this type.
                    continue;
                }

                // Rewrite SchemaProto.types.schema_type
                SchemaTypeConfigProto.Builder typeConfigBuilder = typeConfig.toBuilder();
                removePrefixesFromSchemaType(typeConfigBuilder);
                AppSearchSchema schema = SchemaToProtoConverter.toAppSearchSchema(
                        typeConfigBuilder);

                responseBuilder.setVersion(typeConfig.getVersion());
                responseBuilder.addSchema(schema);

                // Populate account property paths map.
                if (Flags.enableSchemasWipeoutAccountPropertyPaths()
                        && typeConfigBuilder.getAccountPropertiesCount() > 0) {
                    Set<PropertyPath> accountPropertyPaths = new ArraySet<>(
                            typeConfigBuilder.getAccountPropertiesCount());
                    for (String accountPropertyPath :
                            typeConfigBuilder.getAccountPropertiesList()) {
                        accountPropertyPaths.add(new PropertyPath(accountPropertyPath));
                    }
                    responseBuilder.setSchemaTypeWipeoutAccountPropertyPaths(
                            typeConfig.getSchemaType().substring(typePrefix.length()),
                            accountPropertyPaths);
                }

                // Populate visibility info. Since the constructor of VisibilityStore will get
                // schema. Avoid call visibility store before we have already created it.
                if (mDocumentVisibilityStoreLocked != null) {
                    String typeName = typeConfig.getSchemaType().substring(typePrefix.length());
                    InternalVisibilityConfig visibilityConfig =
                            mDocumentVisibilityStoreLocked.getVisibility(prefixedSchemaType);
                    if (visibilityConfig != null) {
                        if (visibilityConfig.isNotDisplayedBySystem()) {
                            responseBuilder.addSchemaTypeNotDisplayedBySystem(typeName);
                        }
                        List<PackageIdentifier> packageIdentifiers =
                                visibilityConfig.getVisibilityConfig().getAllowedPackages();
                        if (!packageIdentifiers.isEmpty()) {
                            responseBuilder.setSchemaTypeVisibleToPackages(typeName,
                                    new ArraySet<>(packageIdentifiers));
                        }
                        Set<Set<Integer>> visibleToPermissions =
                                visibilityConfig.getVisibilityConfig().getRequiredPermissions();
                        if (!visibleToPermissions.isEmpty()) {
                            Set<Set<Integer>> visibleToPermissionsSet =
                                    new ArraySet<>(visibleToPermissions.size());
                            for (Set<Integer> permissionList : visibleToPermissions) {
                                visibleToPermissionsSet.add(new ArraySet<>(permissionList));
                            }

                            responseBuilder.setRequiredPermissionsForSchemaTypeVisibility(typeName,
                                    visibleToPermissionsSet);
                        }

                        // Check for Visibility properties from the overlay
                        PackageIdentifier publiclyVisibleFromPackage =
                                visibilityConfig.getVisibilityConfig()
                                        .getPubliclyVisibleTargetPackage();
                        if (publiclyVisibleFromPackage != null) {
                            responseBuilder.setPubliclyVisibleSchema(
                                    typeName, publiclyVisibleFromPackage);
                        }
                        Set<SchemaVisibilityConfig> visibleToConfigs =
                                visibilityConfig.getVisibleToConfigs();
                        if (!visibleToConfigs.isEmpty()) {
                            responseBuilder.setSchemaTypeVisibleToConfigs(
                                    typeName, visibleToConfigs);
                        }
                    }
                }
            }
            return responseBuilder.build();

        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_SCHEMA,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Retrieves the list of namespaces with at least one document for this package name, database.
     *
     * <p>This method belongs to query group.
     *
     * @param packageName  Package name that owns this schema
     * @param databaseName The name of the database where this schema lives.
     * @throws AppSearchException on IcingSearchEngine error.
     */
    public @NonNull List<String> getNamespaces(
            @NonNull String packageName, @NonNull String databaseName,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            throwIfClosedLocked();
            LogUtil.piiTrace(TAG, "getAllNamespaces, request");
            // We can't just use mNamespaceMap here because we have no way to prune namespaces from
            // mNamespaceMap when they have no more documents (e.g. after setting schema to empty or
            // using deleteByQuery).
            GetAllNamespacesResultProto getAllNamespacesResultProto =
                    mIcingSearchEngineLocked.getAllNamespaces();
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(getAllNamespacesResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineResponseBytes(
                                getAllNamespacesResultProto.getResponseBytes());
            }
            LogUtil.piiTrace(
                    TAG,
                    "getAllNamespaces, response",
                    getAllNamespacesResultProto.getNamespacesCount(),
                    getAllNamespacesResultProto);
            checkSuccess(getAllNamespacesResultProto.getStatus());
            String prefix = createPrefix(packageName, databaseName);
            List<String> results = new ArrayList<>();
            for (int i = 0; i < getAllNamespacesResultProto.getNamespacesCount(); i++) {
                String prefixedNamespace = getAllNamespacesResultProto.getNamespaces(i);
                if (prefixedNamespace.startsWith(prefix)) {
                    results.add(prefixedNamespace.substring(prefix.length()));
                }
            }
            return results;
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_NAMESPACES,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Creates a {@link DocumentProto} from a {@link GenericDocument}.
     *
     * @param packageName   name of the calling package
     * @param databaseName  database name
     * @param doc           a {@link GenericDocument}
     * @param statsBuilder  {@link PutDocumentStats.Builder} to hold the stats for creating
     *                      {@link DocumentProto}.
     */
    @NonNull
    private static DocumentProto createDocumentProto(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull GenericDocument doc,
            PutDocumentStats.@Nullable Builder statsBuilder) {
        String prefix = createPrefix(packageName, databaseName);

        // Generate Document Proto
        long generateDocumentProtoStartTimeMillis = SystemClock.elapsedRealtime();
        DocumentProto.Builder documentBuilder =
                GenericDocumentToProtoConverter.toDocumentProto(doc).toBuilder();
        long generateDocumentProtoEndTimeMillis = SystemClock.elapsedRealtime();

        // Rewrite Document Type
        long rewriteDocumentTypeStartTimeMillis = SystemClock.elapsedRealtime();
        addPrefixToDocument(documentBuilder, prefix);
        long rewriteDocumentTypeEndTimeMillis = SystemClock.elapsedRealtime();
        DocumentProto finalDocument = documentBuilder.build();

        if (statsBuilder != null) {
            statsBuilder
                    .setGenerateDocumentProtoLatencyMillis(
                            (int) (generateDocumentProtoEndTimeMillis
                                    - generateDocumentProtoStartTimeMillis))
                    .setRewriteDocumentTypesLatencyMillis(
                            (int) (rewriteDocumentTypeEndTimeMillis
                                    - rewriteDocumentTypeStartTimeMillis));
        }

        return finalDocument;
    }

    /**
     * Adds a list of {@link GenericDocument} to the AppSearch index.
     *
     * <p>This method belongs to mutate group.
     *
     * <p>When Private Compute Core (PCC) data encapsulation is enabled and {@code callingUid} is a
     * PCC UID, documents can only be put into schema types that were set by a PCC caller. Putting
     * a document of any other schema type fails with {@link AppSearchResult#RESULT_SECURITY_ERROR}
     * in {@code batchResultBuilder}. To put such documents, the PCC caller needs to resend a
     * setSchema request to update the visibility of the schema type first.
     *
     * @param packageName             The package name that owns this document.
     * @param databaseName            The databaseName this document resides in.
     * @param documents               A list of {@link GenericDocument} to index.
     * @param callingUid              The UID of the caller calling putDocuments.
     * @param batchResultBuilder      The builder for returning the batch result.
     * @param sendChangeNotifications Whether to dispatch
     *                                {@link DocumentChangeInfo}
     *                                messages to observers for this change.
     * @param logger                  Optional logger for logging stats.
     * @param persistType             The persist type used to call PersistToDisk inside Icing at
     *                                the end of the Put request. If UNKNOWN, PersistToDisk will not
     *                                be called. See also {@link #persistToDisk(String, int,
     *                                PersistType.Code, AppSearchLogger, CallStats.Builder)}
     *
     * @throws AppSearchException on IcingSearchEngine error.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void batchPutDocuments(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull List<GenericDocument> documents,
            int callingUid,
            AppSearchBatchResult.@NonNull Builder<String, InternalPutDocumentResponse>
                    batchResultBuilder,
            boolean sendChangeNotifications,
            @Nullable AppSearchLogger logger,
            PersistType.@NonNull Code persistType,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        int maxBufferedBytes = mConfig.getMaxByteLimitForBatchPut();
        List<DocumentProto> docProtos = new ArrayList<>();
        List<PutDocumentStats.Builder> statsBuilders = new ArrayList<>();
        int currentTotalBytes = 0;
        String prefix = PrefixUtil.createPrefix(packageName, databaseName);
        Set<AccountProto> newlyAddedAccounts = null;
        Set<Account> allExistingAccounts = null;
        Map<String, Set<String>> prefixedAccountPropertyPaths = null;
        if (mAccountStoreLocked != null) {
            mReadWriteLock.readLock().lock();
            try {
                allExistingAccounts = mAccountStoreLocked.getAllExistingAccounts();
                prefixedAccountPropertyPaths = mSchemaCacheLocked.getPrefixedAccountPropertyPaths();
            } finally {
                mReadWriteLock.readLock().unlock();
            }
        }
        for (int i = 0; i < documents.size(); ++i) {
            if (mAccountStoreLocked != null && allExistingAccounts != null) {
                try {
                    Set<AccountProto> accounts = AccountStore.verifyAccountExists(
                            allExistingAccounts,
                            prefixedAccountPropertyPaths,
                            prefix, documents.get(i));
                    if (accounts != null) {
                        if (newlyAddedAccounts == null) {
                            newlyAddedAccounts = new ArraySet<>();
                        }
                        newlyAddedAccounts.addAll(accounts);
                    }
                } catch (AppSearchException e) {
                    batchResultBuilder.setResult(documents.get(i).getId(), e.toAppSearchResult());
                    continue;
                }
            }
            PutDocumentStats.Builder pStatsBuilder =
                    new PutDocumentStats.Builder(packageName, databaseName);
            DocumentProto docProto = createDocumentProto(packageName, databaseName,
                    documents.get(i), pStatsBuilder);
            int serializedSizeBytes = docProto.getSerializedSize();
            if ((serializedSizeBytes > maxBufferedBytes - currentTotalBytes)
                    && !docProtos.isEmpty()) {
                try {
                    batchPutDocuments(
                            packageName,
                            databaseName,
                            docProtos,
                            callingUid,
                            statsBuilders,
                            batchResultBuilder,
                            /* sendChangeNotifications= */ true,
                            logger,
                            PersistType.Code.UNKNOWN,
                            callStatsBuilder);
                } catch (AppSearchException e) {
                    // Catch the AppSearchException so we can move on to the next batch.
                    // For other exceptions, we allow it throw and stop indexing.
                    Log.e(TAG, "BatchPut failed.", e);
                }
                currentTotalBytes = 0;
                docProtos.clear();
                statsBuilders.clear();
            }
            currentTotalBytes += serializedSizeBytes;
            docProtos.add(docProto);
            statsBuilders.add(pStatsBuilder);
        }

        // Do last flush with persistType passed in, even if docProtos is empty.
        batchPutDocuments(packageName,
                databaseName,
                docProtos,
                callingUid,
                statsBuilders,
                batchResultBuilder,
                sendChangeNotifications,
                logger,
                persistType,
                callStatsBuilder);
        if (mAccountStoreLocked != null && newlyAddedAccounts != null) {
            mAccountStoreLocked.putAccounts(newlyAddedAccounts);
        }
    }

    /**
     * Adds a list of {@link DocumentProto} to the AppSearch index.
     *
     * <p>This method belongs to mutate group.
     *
     * <p>When Private Compute Core (PCC) data encapsulation is enabled and {@code callingUid} is a
     * PCC UID, a document of a schema type that was not set by a PCC caller fails with
     * {@link AppSearchResult#RESULT_SECURITY_ERROR} in {@code batchResultBuilder}.
     *
     * @param packageName             The package name that owns this document.
     * @param databaseName            The databaseName this document resides in.
     * @param documents               A list of {@link DocumentProto} to index.
     * @param callingUid              The UID of the caller calling putDocuments.
     * @param statsBuilders           The corresponding {@link PutDocumentStats.Builder} to
     *                                the documents.
     * @param batchResultBuilder      The builder for returning the batch result.
     * @param sendChangeNotifications Whether to dispatch
     *                                {@link DocumentChangeInfo}
     *                                messages to observers for this change.
     * @param persistType             The persist type used to call PersistToDisk inside Icing at
     *                                the end of the Put request. If UNKNOWN, PersistToDisk will not
     *                                be called. See also
     *                                {@link #persistToDisk(String, int, PersistType.Code, AppSearchLogger, CallStats.Builder)}.
     * @throws AppSearchException on IcingSearchEngine error.
     */
    @OptIn(markerClass = androidx.appsearch.app.ExperimentalAppSearchApi.class)
    private void batchPutDocuments(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull List<DocumentProto> documents,
            int callingUid,
            @NonNull List<PutDocumentStats.Builder> statsBuilders,
            AppSearchBatchResult.@NonNull Builder<String, InternalPutDocumentResponse>
                    batchResultBuilder,
            boolean sendChangeNotifications,
            @Nullable AppSearchLogger logger,
            PersistType.@NonNull Code persistType,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        Preconditions.checkArgument(documents.size() == statsBuilders.size(),
                "documents and statsBuilders should have same size");

        List<PutDocumentStats.Builder> statsNotFilteredOut = new ArrayList<>();
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        String prefix = createPrefix(packageName, databaseName);

        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            throwIfClosedLocked();

            boolean shouldCheckPcc =
                    doesCallerRequirePccEnforcement(callingUid)
                            && mDocumentVisibilityStoreLocked != null;

            PutDocumentRequest.Builder putRequestBuilder =
                    PutDocumentRequest.newBuilder().setPersistType(persistType);
            for (int i = 0; i < documents.size(); ++i) {
                DocumentProto finalDocument = documents.get(i);
                String docId = finalDocument.getUri();
                PutDocumentStats.Builder pStatsBuilder =
                        statsBuilders.get(i)
                                .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                                .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled())
                                .addJavaLockAcquisitionLatencyMillis(
                                        (int)
                                                (javaLockAcquisitionEndTimeMillis
                                                        - totalLatencyStartMillis))
                                .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                                .setLastBlockingOperationLatencyMillis(
                                        mLastReadOrWriteOperationLatencyMillisLocked);
                try {
                    // A PCC caller can only put documents of schema types set by a PCC caller.
                    // Schema types set by a non-PCC caller or without a recorded writer are
                    // readable by non-PCC callers, so PCC data put into them would cross the PCC
                    // boundary. The schema type is not implicitly upgraded to PCC ownership here;
                    // the PCC caller needs to resend a setSchema request instead.
                    if (shouldCheckPcc) {
                        String prefixedSchema = finalDocument.getSchema();
                        InternalVisibilityConfig existingConfig =
                                mDocumentVisibilityStoreLocked.getVisibility(prefixedSchema);
                        if (existingConfig == null
                                || !PccEncapsulationUtil.isPccUid(
                                mVisibilityCheckerLocked, existingConfig.getWriterUid())) {
                            throw new AppSearchException(
                                    AppSearchResult.RESULT_SECURITY_ERROR,
                                    "Cannot put a document of schema type \""
                                            + PrefixUtil.removePrefix(prefixedSchema)
                                            + "\" from a PCC caller. The visibility of the schema"
                                            + " type needs to be updated by resending a setSchema "
                                            + " request from the PCC caller.");
                        }
                    }

                    // Check limits
                    int serializedSizeBytes = finalDocument.getSerializedSize();
                    enforceLimitConfigLocked(packageName, docId,
                            serializedSizeBytes, callStatsBuilder);
                    putRequestBuilder.addDocuments(finalDocument);
                    statsNotFilteredOut.add(pStatsBuilder);
                } catch (Throwable t) {
                    batchResultBuilder.setResult(docId, throwableToFailedResult(t));
                }
            }

            // Put documents
            PutDocumentRequest requestProto = putRequestBuilder.build();
            LogUtil.piiTrace(
                    TAG,
                    "batchPutDocument, request",
                    requestProto.getDocumentsCount(),
                    requestProto);
            BatchPutResultProto batchPutResultProto =
                    mIcingSearchEngineLocked.batchPut(requestProto);
            // Put API may fail, but Icing has internal logic to delete the proto or rebuild index
            // after failure so we need PersistToDisk regardless of the result.
            // TODO(b/417463182): add needsPersistType field into BatchPutResultProto and update the
            //   type according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(batchPutResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                batchPutResultProto.getRequestBytes())
                        .addIcingSearchEngineResponseBytes(
                                batchPutResultProto.getResponseBytes());
            }
            // TODO(b/394875109) We can provide a better debug information for fast trace here.
            LogUtil.piiTrace(
                    TAG, "batchPutDocument", /* fastTraceObj= */ null, batchPutResultProto);

            // Create Results
            List<PutResultProto> putResultProtoList =
                    batchPutResultProto.getPutResultProtosList();
            for (int i = 0; i < putResultProtoList.size(); ++i) {
                PutResultProto putResultProto = putResultProtoList.get(i);
                String docId = putResultProto.getUri();
                try {
                    if (i < statsNotFilteredOut.size()) {
                        PutDocumentStats.Builder pStatsBuilder = statsNotFilteredOut.get(i);
                        pStatsBuilder
                                .setStatusCode(
                                        statusProtoToResultCode(putResultProto.getStatus()))
                                .addGetVmLatencyMillis(putResultProto.getGetVmLatencyMs());
                        AppSearchLoggerHelper.copyNativeStats(
                                putResultProto.getPutDocumentStats(), pStatsBuilder);
                    } else {
                        // since it is just stats, we just log the debug message if
                        // something goes wrong.
                        LogUtil.piiTrace(
                                TAG,
                                "batchPutDocument",
                                "index out of boundary for stats",
                                statsNotFilteredOut);
                    }

                    // If it is a failure, it will throw and the catch section will
                    // set generated result
                    checkSuccess(putResultProto.getStatus());
                    batchResultBuilder.setSuccess(
                            docId,
                            new InternalPutDocumentResponse(
                                    putResultProto.getDocumentExpirationTimestampMs()));

                    // Don't need to check the index here, as request doc list size should
                    // definitely be bigger than response doc list size.
                    DocumentProto documentProto = requestProto.getDocuments(i);
                    if (!docId.equals(documentProto.getUri())) {
                        // This shouldn't happen if native code implemented correctly.
                        // Have a check here just in case something unexpected happens.
                        Log.w(TAG, "id mismatch between request and response for batchPut");
                        continue;
                    }

                    // Only update caches if the document is successfully put to Icing.
                    // Prefixed namespace needed here.
                    mNamespaceCacheLocked.addToDocumentNamespaceMap(
                            prefix, documentProto.getNamespace());
                    if (!Flags.enableDocumentLimiterReplaceTracking()
                            || !putResultProto.getWasReplacement()) {
                        // If the document was a replacement, then there is no need to report it
                        // because the number of documents has not changed. We only need to
                        // report "true" additions to the DocumentLimiter.
                        // Although a replacement document will consume a document id,
                        // the limit is only intended to apply to "living" documents.
                        // It is the responsibility of AppSearch's optimization task to reclaim
                        // space when needed.
                        mDocumentLimiterLocked.reportDocumentAdded(
                                packageName,
                                () ->
                                        getRawStorageInfoProto(callStatsBuilder)
                                                .getDocumentStorageInfo()
                                                .getNamespaceStorageInfoList());
                    }
                    // Prepare notifications
                    if (sendChangeNotifications) {
                        mObserverManager.onDocumentChange(
                                packageName,
                                databaseName,
                                removePrefix(documentProto.getNamespace()),
                                removePrefix(documentProto.getSchema()),
                                documentProto.getUri(),
                                mDocumentVisibilityStoreLocked,
                                mVisibilityCheckerLocked);
                    }
                } catch (Throwable t) {
                    batchResultBuilder.setResult(docId, throwableToFailedResult(t));
                }
            }

            if (requestProto.getPersistType() != PersistType.Code.UNKNOWN) {
                checkSuccess(batchPutResultProto.getPersistToDiskResultProto().getStatus());
            }
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_PUT_DOCUMENTS,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();

            if (logger != null && !statsBuilders.isEmpty()) {
                // This seems broken and no easy way to get accurate number.
                int avgTotalLatencyMs =
                        (int)
                                ((SystemClock.elapsedRealtime() - totalLatencyStartMillis)
                                        / statsBuilders.size());
                for (int i = 0; i < statsBuilders.size(); ++i) {
                    PutDocumentStats.Builder pStatsBuilder = statsBuilders.get(i);
                    pStatsBuilder.setTotalLatencyMillis(avgTotalLatencyMs);
                    logger.logStats(pStatsBuilder.build());
                }
            }
        }
    }

    /**
     * Adds a document to the AppSearch index.
     *
     * <p>This method belongs to mutate group.
     *
     * @param packageName             The package name that owns this document.
     * @param databaseName            The databaseName this document resides in.
     * @param document                The document to index.
     * @param sendChangeNotifications Whether to dispatch
     *                                {@link DocumentChangeInfo}
     *                                messages to observers for this change.
     * @return {@link InternalPutDocumentResponse}
     * @throws AppSearchException on IcingSearchEngine error.
     *
     * @deprecated use {@link #batchPutDocuments(String, String, List,
     *                          int, AppSearchBatchResult.Builder, boolean, AppSearchLogger,
     *                          PersistType.Code, CallStats.Builder)}
     */
    // TODO(b/394875109) keep this for now to make code sync easier.
    @Deprecated
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public @NonNull InternalPutDocumentResponse putDocument(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull GenericDocument document,
            boolean sendChangeNotifications,
            @Nullable AppSearchLogger logger,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        PutDocumentStats.Builder pStatsBuilder = null;
        if (logger != null) {
            pStatsBuilder = new PutDocumentStats.Builder(packageName, databaseName)
                    .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                    .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled());
        }
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;

        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            throwIfClosedLocked();

            String prefix = createPrefix(packageName, databaseName);
            Set<AccountProto> newAddingAccounts = null;
            if (mAccountStoreLocked != null) {
                newAddingAccounts = AccountStore.verifyAccountExists(
                        mAccountStoreLocked.getAllExistingAccounts(),
                        mSchemaCacheLocked.getPrefixedAccountPropertyPaths(), prefix, document);
            }

            // Generate Document Proto
            long generateDocumentProtoStartTimeMillis = SystemClock.elapsedRealtime();
            DocumentProto.Builder documentBuilder = GenericDocumentToProtoConverter.toDocumentProto(
                    document).toBuilder();
            long generateDocumentProtoEndTimeMillis = SystemClock.elapsedRealtime();

            // Rewrite Document Type
            long rewriteDocumentTypeStartTimeMillis = SystemClock.elapsedRealtime();
            addPrefixToDocument(documentBuilder, prefix);
            long rewriteDocumentTypeEndTimeMillis = SystemClock.elapsedRealtime();
            DocumentProto finalDocument = documentBuilder.build();

            // Check limits
            enforceLimitConfigLocked(packageName, finalDocument.getUri(),
                    finalDocument.getSerializedSize(), callStatsBuilder);

            // Insert document
            LogUtil.piiTrace(TAG, "putDocument, request", finalDocument.getUri(), finalDocument);
            PutResultProto putResultProto = mIcingSearchEngineLocked.put(finalDocument);
            // Put API may fail, but Icing has internal logic to delete the proto or rebuild index
            // after failure so we need PersistToDisk regardless of the result.
            // TODO(b/417463182): add needsPersistType field into PutResultProto and update the type
            //   according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            LogUtil.piiTrace(
                    TAG, "putDocument, response", putResultProto.getStatus(), putResultProto);

            // Logging stats
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(putResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                putResultProto.getRequestBytes())
                        .addIcingSearchEngineResponseBytes(
                                putResultProto.getResponseBytes());
            }
            if (pStatsBuilder != null) {
                pStatsBuilder
                        .addJavaLockAcquisitionLatencyMillis(
                                (int) (javaLockAcquisitionEndTimeMillis - totalLatencyStartMillis))
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked)
                        .setStatusCode(statusProtoToResultCode(putResultProto.getStatus()))
                        .setGenerateDocumentProtoLatencyMillis(
                                (int) (generateDocumentProtoEndTimeMillis
                                        - generateDocumentProtoStartTimeMillis))
                        .setRewriteDocumentTypesLatencyMillis(
                                (int) (rewriteDocumentTypeEndTimeMillis
                                        - rewriteDocumentTypeStartTimeMillis))
                        .addGetVmLatencyMillis(putResultProto.getGetVmLatencyMs());
                AppSearchLoggerHelper.copyNativeStats(putResultProto.getPutDocumentStats(),
                        pStatsBuilder);
            }

            checkSuccess(putResultProto.getStatus());

            // Only update caches if the document is successfully put to Icing.

            mNamespaceCacheLocked.addToDocumentNamespaceMap(prefix, finalDocument.getNamespace());
            if (!Flags.enableDocumentLimiterReplaceTracking()
                    || !putResultProto.getWasReplacement()) {
                // If the document was a replacement, then there is no need to report it because the
                // number of documents has not changed. We only need to report "true" additions to
                // the DocumentLimiter.
                // Although a replacement document will consume a document id, the limit is only
                // intended to apply to "living" documents. It is the responsibility of AppSearch's
                // optimization task to reclaim space when needed.
                mDocumentLimiterLocked.reportDocumentAdded(
                        packageName,
                        () -> getRawStorageInfoProto(callStatsBuilder).getDocumentStorageInfo()
                                .getNamespaceStorageInfoList());
            }

            if (mAccountStoreLocked != null && newAddingAccounts != null) {
                mAccountStoreLocked.putAccounts(newAddingAccounts);
            }

            // Prepare notifications
            if (sendChangeNotifications) {
                mObserverManager.onDocumentChange(
                        packageName,
                        databaseName,
                        document.getNamespace(),
                        document.getSchemaType(),
                        document.getId(),
                        mDocumentVisibilityStoreLocked,
                        mVisibilityCheckerLocked);
            }
            return new InternalPutDocumentResponse(
                    putResultProto.getDocumentExpirationTimestampMs());
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_PUT_DOCUMENT,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();

            if (pStatsBuilder != null && logger != null) {
                long totalEndTimeMillis = SystemClock.elapsedRealtime();
                pStatsBuilder.setTotalLatencyMillis(
                        (int) (totalEndTimeMillis - totalLatencyStartMillis));
                logger.logStats(pStatsBuilder.build());
            }
        }
    }

    /**
     * Updates the internal account store to reflect the current set of device accounts,
     * handling additions, renames, and removals.
     *
     * <p>This method synchronizes the internal cache with {@code allExistingAccounts} and processes
     * any {@code renamedAccounts}. Identifies accounts that have been removed and purges any
     * associated documents from the index to ensure data privacy and consistency.
     *
     * @param allExistingAccounts The complete set of current system {@link Account}s.
     * @param renamedAccounts A map of {@code <OldAccount, NewAccount>} for accounts that were
     * renamed.
     * @throws AppSearchException If an error occurs while updating the store or removing documents.
     */
    @ExperimentalAppSearchApi
    public void updateAccountStore(@NonNull Set<Account> allExistingAccounts,
            @NonNull Map<Account, Account> renamedAccounts) throws AppSearchException {
        if (mAccountStoreLocked == null) {
            return;
        }

        mReadWriteLock.writeLock().lock();
        try {
            Set<AccountProto> deletedAccounts = mAccountStoreLocked.updateAccounts(
                    allExistingAccounts, renamedAccounts);
            mAccountStoreLocked.removeAccountDocuments(
                    mSchemaCacheLocked.getPrefixedAccountPropertyPaths(), this, deletedAccounts);
        } finally {
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Gets the {@link ParcelFileDescriptor} for write purpose of the given
     * {@link AppSearchBlobHandle}.
     *
     * <p> Only one opened {@link ParcelFileDescriptor} is allowed for each
     * {@link AppSearchBlobHandle}. The same {@link ParcelFileDescriptor} will be returned if it is
     * not closed by caller.
     *
     * <p>When PCC data encapsulation is enabled and {@code callingUid} is a PCC UID, blobs can only
     * be opened for write in namespaces whose visibility was set by a PCC caller.
     * Opening a blob for write in any other namespace fails with
     * {@link AppSearchResult#RESULT_SECURITY_ERROR}.
     *
     * @param packageName    The package name that owns this blob.
     * @param databaseName   The databaseName this blob resides in.
     * @param handle         The {@link AppSearchBlobHandle} represent the blob.
     * @param callingUid     The UID of the caller, or {@link InternalVisibilityConfig#INVALID_UID}
     *                       if it is unknown
     * @throws AppSearchException with {@link AppSearchResult#RESULT_SECURITY_ERROR} if a PCC caller
     *                            opens a blob in a namespace whose visibility was not set by a PCC
     *                            caller.
     */
    public @NonNull ParcelFileDescriptor openWriteBlob(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull AppSearchBlobHandle handle,
            int callingUid,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException, IOException {
        if (mRevocableFileDescriptorStore == null) {
            throw new UnsupportedOperationException(
                    "BLOB_STORAGE is not available on this AppSearch implementation.");
        }
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            throwIfClosedLocked();
            verifyCallingBlobHandle(packageName, databaseName, handle);
            // A PCC caller can only write blobs in namespaces whose visibility was set by a PCC
            // caller.
            // This check must happen before an already opened fd for the handle is returned below,
            // since that fd may have been opened by a non-PCC caller.
            if (doesCallerRequirePccEnforcement(callingUid)
                    && !isPccBlobNamespace(
                            createPrefix(packageName, databaseName) + handle.getNamespace())) {
                throw new AppSearchException(
                        AppSearchResult.RESULT_SECURITY_ERROR,
                        "Cannot open a blob for write in namespace \""
                                + handle.getNamespace()
                                + "\" from a PCC caller. The visibility of the blob namespace"
                                + " needs to be updated by sending a setBlobVisibility request"
                                + " from the PCC caller first.");
            }
            ParcelFileDescriptor pfd = mRevocableFileDescriptorStore
                    .getOpenedRevocableFileDescriptorForWrite(packageName, handle);
            if (pfd != null) {
                // There is already an opened pfd for write with same blob handle, just return the
                // already opened one.
                return pfd;
            }
            mRevocableFileDescriptorStore.checkBlobStoreLimit(packageName);
            PropertyProto.BlobHandleProto blobHandleProto =
                    BlobHandleToProtoConverter.toBlobHandleProto(handle);
            BlobProto result = mIcingSearchEngineLocked.openWriteBlob(blobHandleProto);
            // TODO(b/417463182): add needsPersistType field into BlobProto and update the type
            //   according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                blobHandleProto.getSerializedSize())
                        .addIcingSearchEngineResponseBytes(
                                result.getSerializedSize());
            }
            pfd = retrieveFileDescriptorLocked(result,
                    ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_READ_WRITE);
            mNamespaceCacheLocked.addToBlobNamespaceMap(createPrefix(packageName, databaseName),
                    blobHandleProto.getNamespace());

            return mRevocableFileDescriptorStore.wrapToRevocableFileDescriptor(
                    packageName, handle, pfd, ParcelFileDescriptor.MODE_READ_WRITE);
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_OPEN_WRITE_BLOB,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Remove and delete the blob file of given {@link AppSearchBlobHandle} from AppSearch
     * storage.
     *
     * <p> This method will delete pending blob or committed blobs. Remove blobs that have reference
     * documents linked to it will make those reference document has nothing to read.
     *
     * @param packageName    The package name that owns this blob.
     * @param databaseName   The databaseName this blob resides in.
     * @param handle         The {@link AppSearchBlobHandle} represent the blob.
     */
    public void removeBlob(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull AppSearchBlobHandle handle,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException, IOException {
        if (mRevocableFileDescriptorStore == null) {
            throw new UnsupportedOperationException(
                    "BLOB_STORAGE is not available on this AppSearch implementation.");
        }
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            verifyCallingBlobHandle(packageName, databaseName, handle);

            PropertyProto.BlobHandleProto blobHandleProto =
                    BlobHandleToProtoConverter.toBlobHandleProto(handle);
            BlobProto result = mIcingSearchEngineLocked.removeBlob(blobHandleProto);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                blobHandleProto.getSerializedSize())
                        .addIcingSearchEngineResponseBytes(
                                result.getSerializedSize());
            }
            checkSuccess(result.getStatus());
            // TODO(b/417463182): add needsPersistType field into BlobProto and update the type
            //   according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            if (Flags.enableAppSearchManageBlobFiles()) {
                File blobFileToRemove = getSafeBlobFileLocked(result.getFileName());
                if (!blobFileToRemove.delete()) {
                    throw new AppSearchException(AppSearchResult.RESULT_IO_ERROR,
                            "Cannot delete the blob file: " + blobFileToRemove.getName());
                }
            }
            mRevocableFileDescriptorStore.revokeFdForWrite(packageName, handle);
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_REMOVE_BLOB,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Verifies the integrity of a blob file by comparing its SHA-256 digest with the expected
     * digest.
     *
     * <p>This method is used when AppSearch manages blob files directly. It opens the blob file
     * associated with the given {@link AppSearchBlobHandle}, calculates its SHA-256 digest, and
     * compares it with the digest provided in the handle. If the file does not exist or the
     * calculated digest does not match the expected digest, the blob is considered invalid and is
     * removed.
     *
     * @param handle The {@link AppSearchBlobHandle} representing the blob to verify.
     * @throws AppSearchException if the blob file does not exist, the calculated digest does not
     *                            match the expected digest, or if there is an error removing the
     *                            invalid blob.
     * @throws IOException        if there is an error opening or reading the blob file.
     */
    @GuardedBy("mReadWriteLock")
    private void verifyBlobIntegrityLocked(@NonNull AppSearchBlobHandle handle)
            throws AppSearchException, IOException {
        // Since the blob has not yet been committed, we open the blob for *write* again to
        // get the file name.
        BlobProto result = mIcingSearchEngineLocked.openWriteBlob(
                BlobHandleToProtoConverter.toBlobHandleProto(handle));
        checkSuccess(result.getStatus());
        // TODO(b/417463182): add needsPersistType field into BlobProto and update the type
        //   according to it instead of using DEFAULT_PERSIST_TYPE.
        updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
        File blobFile = getSafeBlobFileLocked(result.getFileName());
        boolean fileExists = blobFile.exists();
        boolean digestMatches = false;

        if (fileExists) {
            // Read the file to check the digest.
            byte[] digest;
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(blobFile,
                    ParcelFileDescriptor.MODE_READ_ONLY);
            try (InputStream inputStream =
                         new ParcelFileDescriptor.AutoCloseInputStream(pfd);
                 DigestInputStream digestInputStream =
                         new DigestInputStream(inputStream, MessageDigest.getInstance("SHA-256"))) {
                byte[] buffer = new byte[8192];
                while (digestInputStream.read(buffer) != -1) {
                    // pass
                }
                digest = digestInputStream.getMessageDigest().digest();
            } catch (NoSuchAlgorithmException e) {
                throw new AppSearchException(AppSearchResult.RESULT_INTERNAL_ERROR,
                        "Failed to get MessageDigest for SHA-256.", e);
            }
            digestMatches = Arrays.equals(digest, handle.getSha256Digest());
        }

        // If the file does not exist or the digest is wrong, delete the blob and throw
        // an exception.
        if (!fileExists || !digestMatches) {
            BlobProto removeResult = mIcingSearchEngineLocked.removeBlob(
                    BlobHandleToProtoConverter.toBlobHandleProto(handle));
            checkSuccess(removeResult.getStatus());
            // TODO(b/417463182): add needsPersistType field into BlobProto and update the type
            //   according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);

            if (!fileExists) {
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Cannot find the blob for handle: " + handle);
            } else {
                File blobFileToRemove = getSafeBlobFileLocked(removeResult.getFileName());
                if (!blobFileToRemove.delete()) {
                    throw new AppSearchException(AppSearchResult.RESULT_IO_ERROR,
                            "Cannot delete the blob file: " + blobFileToRemove.getName());
                }
                throw new AppSearchException(AppSearchResult.RESULT_INVALID_ARGUMENT,
                        "The blob content doesn't match to the digest.");
            }
        }
    }

    /**
     * Commits and seals the blob represented by the given {@link AppSearchBlobHandle}.
     *
     * <p>After this call, the blob is readable via {@link #openReadBlob}. And any rewrite is not
     * allowed.
     *
     * <p>If {@code symmetricKey} is non-null, the raw symmetric DEK is passed to the isolated
     * storage service (pVM), which keeps it in its encrypted storage. The DEK is never stored
     * outside the pVM: if the data of this instance is not stored in the pVM, this throws {@link
     * AppSearchResult#RESULT_UNAVAILABLE} and the blob is left uncommitted.
     *
     * @param packageName  The package name that owns this blob.
     * @param databaseName The databaseName this blob resides in.
     * @param handle       The {@link AppSearchBlobHandle} represent the blob.
     * @param symmetricKey The raw symmetric DEK when committing an encrypted blob, or {@code null}
     *                     for an unencrypted blob.
     * @param aeadParams   Optional AEAD parameters of an encrypted blob.
     * @param ownerTag     Optional opaque tag identifying the owner of an encrypted blob.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void commitBlob(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull AppSearchBlobHandle handle,
            byte @Nullable [] symmetricKey,
            byte @Nullable [] aeadParams,
            byte @Nullable [] ownerTag,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException, IOException {
        if (mRevocableFileDescriptorStore == null) {
            throw new UnsupportedOperationException(
                    "BLOB_STORAGE is not available on this AppSearch implementation.");
        }
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        mReadWriteLock.writeLock().lock();
        long javaLockAcquisitionEndTimeMillis = 0;
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            verifyCallingBlobHandle(packageName, databaseName, handle);

            // Only the isolated storage pVM protects the DEK. Any other Icing instance would
            // persist the raw DEK next to the encrypted blob, so fail before committing anything.
            // The blob stays pending and the caller still owns the DEK.
            // TODO(b/564581503): Let IcingSearchEngineInterface report whether it supports
            //   encrypted blobs instead of checking the VM state here.
            boolean isIcingSearchEngineProtectingBlobKeys =
                    Flags.enableCommitEncryptedBlob() && mLaunchVmFeatures.isVmEnabled();
            if (symmetricKey != null && !isIcingSearchEngineProtectingBlobKeys) {
                throw new AppSearchException(
                        AppSearchResult.RESULT_UNAVAILABLE,
                        "Encrypted blobs can only be committed when AppSearch data is stored in"
                                + " isolated storage.");
            }

            // If AppSearch manages blob files, it is responsible for verifying the digest of the
            // blob file.
            if (Flags.enableAppSearchManageBlobFiles()) {
                verifyBlobIntegrityLocked(handle);
            }

            PropertyProto.BlobHandleProto blobHandleProto =
                    BlobHandleToProtoConverter.toBlobHandleProto(handle);
            BlobProto result;
            if (symmetricKey == null) {
                result = mIcingSearchEngineLocked.commitBlob(blobHandleProto);
            } else {
                // TODO(b/564581503): Store ownerTag in BlobKeyProto once Icing supports it.
                BlobKeyProto.Builder blobKeyProtoBuilder =
                        BlobKeyProto.newBuilder().setKey(ByteString.copyFrom(symmetricKey));
                if (aeadParams != null) {
                    blobKeyProtoBuilder.setAeadParams(ByteString.copyFrom(aeadParams));
                }
                result = mIcingSearchEngineLocked.commitEncryptedBlob(
                        blobHandleProto, blobKeyProtoBuilder.build());
            }

            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                blobHandleProto.getSerializedSize())
                        .addIcingSearchEngineResponseBytes(
                                result.getSerializedSize());
            }
            checkSuccess(result.getStatus());
            // TODO(b/417463182): add needsPersistType field into BlobProto and update the type
            //   according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            // The blob is committed and sealed, revoke the sent pfd for writing.
            mRevocableFileDescriptorStore.revokeFdForWrite(packageName, handle);
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    Flags.enableCommitEncryptedBlob() && symmetricKey != null
                            ? BaseStats.CALL_TYPE_COMMIT_ENCRYPTED_BLOB
                            : BaseStats.CALL_TYPE_COMMIT_BLOB,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Re-wraps the Data Encryption Key (DEK) for the committed encrypted blob represented by the
     * given {@link AppSearchBlobHandle} using the provided server public key and attestation.
     *
     * @param packageName       The package name that owns this blob.
     * @param databaseName      The databaseName this blob resides in.
     * @param handle            The {@link AppSearchBlobHandle} representing the blob.
     * @param callerAccess      Visibility access info of the calling app.
     * @param serverPublicKey   The server's ephemeral public key for HPKE encapsulation.
     * @param serverAttestation The server's attestation payload.
     * @return The {@link WrappedBlobEncryptionKey} containing the wrapped DEK and AEAD
     * parameters.
     * @throws AppSearchException with {@link AppSearchResult#RESULT_NOT_FOUND} if the blob or its
     *                            encryption key does not exist, or the caller is not allowed to
     *                            read the blob
     */
    @RequiresFlag(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public @NonNull WrappedBlobEncryptionKey rewrapBlobKey(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull AppSearchBlobHandle handle,
            @NonNull CallerAccess callerAccess,
            byte @NonNull [] serverPublicKey,
            byte @NonNull [] serverAttestation,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        if (mRevocableFileDescriptorStore == null) {
            throw new UnsupportedOperationException(
                    "BLOB_STORAGE is not available on this AppSearch implementation.");
        }
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            verifyCallingBlobHandle(packageName, databaseName, handle);
            // Only the isolated storage pVM verifies the server attestation and re-wraps the DEK.
            // No other Icing instance supports re-wrapping blob keys.
            // TODO(b/564581503): Let the Icing implementations that do not support this throw
            //   instead of checking the VM state here.
            if (!Flags.enableCommitEncryptedBlob() || !mLaunchVmFeatures.isVmEnabled()) {
                throw new AppSearchException(
                        AppSearchResult.RESULT_UNAVAILABLE,
                        "Blob keys can only be rewrapped when AppSearch data is stored in"
                                + " isolated storage.");
            }
            PropertyProto.BlobHandleProto blobHandleProto =
                    BlobHandleToProtoConverter.toBlobHandleProto(handle);
            // Same as openReadBlob: with PCC data encapsulation or tag-scoped package visibility,
            // self-access is verified by the VisibilityChecker.
            if ((Flags.enablePccDataEncapsulation()
                            || Flags.enableSchemaVisibleToPackageWithTags())
                    && !VisibilityUtil.isSchemaSearchableByCaller(
                            callerAccess,
                            packageName,
                            createPrefix(packageName, databaseName) + handle.getNamespace(),
                            mBlobVisibilityStoreLocked,
                            mVisibilityCheckerLocked)) {
                // Caller doesn't have access to this namespace.
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Cannot find the blob for handle: "
                                + blobHandleProto.getDigest().toStringUtf8());
            }
            BlobProto result = mIcingSearchEngineLocked.rewrapBlobKey(
                    blobHandleProto, serverPublicKey, serverAttestation);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                blobHandleProto.getSerializedSize()
                                        + serverPublicKey.length
                                        + serverAttestation.length)
                        .addIcingSearchEngineResponseBytes(result.getSerializedSize());
            }
            checkSuccess(result.getStatus());
            if (!result.hasBlobKey()) {
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Cannot find encryption key for blob: " + handle);
            }
            BlobKeyProto blobKey = result.getBlobKey();
            return new WrappedBlobEncryptionKey(
                    blobKey.getKey().toByteArray(),
                    blobKey.hasAeadParams() ? blobKey.getAeadParams().toByteArray() : null);
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_WRAPPED_BLOB_ENCRYPTION_KEYS,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Re-wraps the Data Encryption Key (DEK) for the committed encrypted blob represented by the
     * given {@link AppSearchBlobHandle} using the provided server public key and attestation, if
     * the blob is visible to the caller.
     *
     * <p>The target must be committed via {@link #commitBlob}.
     *
     * @param handle            The {@link AppSearchBlobHandle} representing the blob.
     * @param serverPublicKey   The server's ephemeral public key for HPKE encapsulation.
     * @param serverAttestation The server's attestation payload.
     * @param access            The {@link CallerAccess} info of the calling app.
     * @return The {@link WrappedBlobEncryptionKey} containing the wrapped DEK and AEAD
     * parameters.
     */
    @RequiresFlag(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public @NonNull WrappedBlobEncryptionKey globalRewrapBlobKey(
            @NonNull AppSearchBlobHandle handle,
            byte @NonNull [] serverPublicKey,
            byte @NonNull [] serverAttestation,
            @NonNull CallerAccess access,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        if (mRevocableFileDescriptorStore == null) {
            throw new UnsupportedOperationException(
                    "BLOB_STORAGE is not available on this AppSearch implementation.");
        }

        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            // Only the isolated storage pVM verifies the server attestation and re-wraps the DEK.
            // No other Icing instance supports re-wrapping blob keys.
            // TODO(b/564581503): Let the Icing implementations that do not support this throw
            //   instead of checking the VM state here.
            if (!Flags.enableCommitEncryptedBlob() || !mLaunchVmFeatures.isVmEnabled()) {
                throw new AppSearchException(
                        AppSearchResult.RESULT_UNAVAILABLE,
                        "Blob keys can only be rewrapped when AppSearch data is stored in"
                                + " isolated storage.");
            }
            String prefixedNamespace =
                    createPrefix(handle.getPackageName(), handle.getDatabaseName())
                            + handle.getNamespace();
            PropertyProto.BlobHandleProto blobHandleProto =
                    BlobHandleToProtoConverter.toBlobHandleProto(handle);
            // We are using namespace to check blob's visibility.
            if (!VisibilityUtil.isSchemaSearchableByCaller(
                    access,
                    handle.getPackageName(),
                    prefixedNamespace,
                    mBlobVisibilityStoreLocked,
                    mVisibilityCheckerLocked)) {
                // Caller doesn't have access to this namespace.
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Cannot find the blob for handle: "
                                + blobHandleProto.getDigest().toStringUtf8());
            }

            BlobProto result = mIcingSearchEngineLocked.rewrapBlobKey(
                    blobHandleProto, serverPublicKey, serverAttestation);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                blobHandleProto.getSerializedSize()
                                        + serverPublicKey.length
                                        + serverAttestation.length)
                        .addIcingSearchEngineResponseBytes(result.getSerializedSize());
            }
            checkSuccess(result.getStatus());
            if (!result.hasBlobKey()) {
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Cannot find encryption key for blob: " + handle);
            }
            BlobKeyProto blobKey = result.getBlobKey();
            return new WrappedBlobEncryptionKey(
                    blobKey.getKey().toByteArray(),
                    blobKey.hasAeadParams() ? blobKey.getAeadParams().toByteArray() : null);
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GLOBAL_GET_WRAPPED_BLOB_ENCRYPTION_KEYS,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Gets the {@link ParcelFileDescriptor} for read only purpose of the given
     * {@link AppSearchBlobHandle}.
     *
     * <p>The target must be committed via {@link #commitBlob};
     *
     * <p>When PCC data encapsulation is enabled, the caller's access to the blob's namespace is
     * verified through {@code callerAccess} and the {@link VisibilityChecker}.
     *
     * @param packageName  The package name that owns this blob.
     * @param databaseName The databaseName this blob resides in.
     * @param handle       The {@link AppSearchBlobHandle} represent the blob.
     * @param callerAccess Visibility access info of the calling app.
     * @throws AppSearchException with {@link AppSearchResult#RESULT_NOT_FOUND} if the blob does not
     *                            exist or the caller is not allowed to read it
     */
    public @NonNull ParcelFileDescriptor openReadBlob(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull AppSearchBlobHandle handle,
            @NonNull CallerAccess callerAccess,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException, IOException {
        if (mRevocableFileDescriptorStore == null) {
            throw new UnsupportedOperationException(
                    "BLOB_STORAGE is not available on this AppSearch implementation.");
        }

        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            verifyCallingBlobHandle(packageName, databaseName, handle);
            mRevocableFileDescriptorStore.checkBlobStoreLimit(packageName);
            PropertyProto.BlobHandleProto blobHandleProto =
                    BlobHandleToProtoConverter.toBlobHandleProto(handle);
            // Before PCC data encapsulation and tag-scoped package visibility, the owning package
            // always has access to its own blobs. With either enabled, self-access is verified by
            // the VisibilityChecker. We are using namespace to check blob's visibility.
            if ((Flags.enablePccDataEncapsulation()
                            || Flags.enableSchemaVisibleToPackageWithTags())
                    && !VisibilityUtil.isSchemaSearchableByCaller(
                            callerAccess,
                            packageName,
                            createPrefix(packageName, databaseName) + handle.getNamespace(),
                            mBlobVisibilityStoreLocked,
                            mVisibilityCheckerLocked)) {
                // Caller doesn't have access to this namespace.
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Cannot find the blob for handle: "
                                + blobHandleProto.getDigest().toStringUtf8());
            }
            BlobProto result = mIcingSearchEngineLocked.openReadBlob(blobHandleProto);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                blobHandleProto.getSerializedSize())
                        .addIcingSearchEngineResponseBytes(
                                result.getSerializedSize());
            }
            ParcelFileDescriptor pfd = retrieveFileDescriptorLocked(result,
                    ParcelFileDescriptor.MODE_READ_ONLY);

            // We do NOT need to look up the revocable file descriptor for read, skip passing the
            // blob handle key.
            return mRevocableFileDescriptorStore.wrapToRevocableFileDescriptor(
                    packageName, /*blobHandle=*/null, pfd, ParcelFileDescriptor.MODE_READ_ONLY);
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_OPEN_READ_BLOB,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Gets the {@link ParcelFileDescriptor} for read only purpose of the given
     * {@link AppSearchBlobHandle}.
     *
     * <p>The target must be committed via {@link #commitBlob};
     *
     * @param handle         The {@link AppSearchBlobHandle} represent the blob.
     */
    public @NonNull ParcelFileDescriptor globalOpenReadBlob(@NonNull AppSearchBlobHandle handle,
            @NonNull CallerAccess access,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException, IOException {
        if (mRevocableFileDescriptorStore == null) {
            throw new UnsupportedOperationException(
                    "BLOB_STORAGE is not available on this AppSearch implementation.");
        }

        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            mRevocableFileDescriptorStore.checkBlobStoreLimit(access.getCallingPackageName());
            String prefixedNamespace =
                    createPrefix(handle.getPackageName(), handle.getDatabaseName())
                            + handle.getNamespace();
            PropertyProto.BlobHandleProto blobHandleProto =
                    BlobHandleToProtoConverter.toBlobHandleProto(handle);
            // We are using namespace to check blob's visibility.
            if (!VisibilityUtil.isSchemaSearchableByCaller(
                    access,
                    handle.getPackageName(),
                    prefixedNamespace,
                    mBlobVisibilityStoreLocked,
                    mVisibilityCheckerLocked)) {
                // Caller doesn't have access to this namespace.
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Cannot find the blob for handle: "
                                + blobHandleProto.getDigest().toStringUtf8());
            }

            BlobProto result = mIcingSearchEngineLocked.openReadBlob(blobHandleProto);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                blobHandleProto.getSerializedSize())
                        .addIcingSearchEngineResponseBytes(
                                result.getSerializedSize());
            }
            ParcelFileDescriptor pfd = retrieveFileDescriptorLocked(result,
                    ParcelFileDescriptor.MODE_READ_ONLY);

            // We do NOT need to look up the revocable file descriptor for read, skip passing the
            // blob handle key.
            return mRevocableFileDescriptorStore.wrapToRevocableFileDescriptor(
                    access.getCallingPackageName(),
                    /*blobHandle=*/null,
                    pfd,
                    ParcelFileDescriptor.MODE_READ_ONLY);
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GLOBAL_OPEN_READ_BLOB,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Updates the visibility configuration for a specified namespace within a blob storage.
     *
     * <p>This method configures the visibility blob namespaces in the given specific database.
     *
     * <p>When Private Compute Core (PCC) data encapsulation is enabled and a valid {@code
     * callingUid} is provided:
     * <ul>
     *   <li>Each configured or existing blob namespace in the database has its {@code writerUid}
     *       set to {@code callingUid}.
     *   <li>If a PCC caller modifies an existing non-PCC blob namespace, the namespace is
     *       implicitly upgraded to PCC ownership while preserving existing blobs.
     *   <li>If a non-PCC caller modifies or reverts an existing PCC blob namespace, the downgrade
     *       is only allowed if no blobs currently exist in that namespace; if any blobs exist in
     *       the downgraded PCC namespace, an {@link AppSearchException} with {@link
     *       AppSearchResult#RESULT_SECURITY_ERROR} is thrown and the visibility downgrade is
     *       rejected until the caller deletes the PCC blobs.
     * </ul>
     *
     * <p>After applying the new visibility configurations, the method identifies and removes any
     * existing visibility settings that do not included in the new visibility configurations from
     * the visibility store.
     *
     * @param packageName       The package name that owns these blobs.
     * @param databaseName      The databaseName these blobs resides in.
     * @param visibilityConfigs a list of {@link InternalVisibilityConfig} objects representing the
     *                          visibility configurations to be set for the specified namespace.
     * @param callingUid        The UID of the caller calling setBlobVisibility.
     * @param callStatsBuilder  The builder for returning call stats.
     * @throws AppSearchException if an error occurs while updating the visibility configurations or
     *                            if a non-PCC caller attempts to downgrade a PCC blob namespace
     *                            that still contains blobs.
     */
    public void setBlobNamespaceVisibility(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull List<InternalVisibilityConfig> visibilityConfigs,
            int callingUid,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            if (mBlobVisibilityStoreLocked != null) {
                String prefix = createPrefix(packageName, databaseName);
                Set<String> removedVisibilityConfigs =
                        mNamespaceCacheLocked.getPrefixedBlobNamespaces(prefix);
                if (removedVisibilityConfigs == null) {
                    removedVisibilityConfigs = new ArraySet<>();
                } else {
                    // wrap it to allow rewriteVisibilityConfigs modify it.
                    removedVisibilityConfigs = new ArraySet<>(removedVisibilityConfigs);
                }

                if (Flags.enablePccDataEncapsulation()
                        && callingUid != InternalVisibilityConfig.INVALID_UID) {
                    List<String> downgradedPccNamespacesUnprefixed =
                            PccEncapsulationUtil.calculateDowngradedPccBlobNamespaces(
                                    mBlobVisibilityStoreLocked,
                                    mVisibilityCheckerLocked,
                                    packageName,
                                    databaseName,
                                    callingUid,
                                    visibilityConfigs,
                                    removedVisibilityConfigs);
                    if (!downgradedPccNamespacesUnprefixed.isEmpty()) {
                        Set<String> nonEmptyPccNamespaces =
                                getNonEmptyBlobNamespacesLocked(
                                        packageName,
                                        databaseName,
                                        new ArraySet<>(downgradedPccNamespacesUnprefixed));
                        if (!nonEmptyPccNamespaces.isEmpty()) {
                            throw new AppSearchException(
                                    AppSearchResult.RESULT_SECURITY_ERROR,
                                    "Cannot modify PCC-written blob namespace(s) from a non-PCC "
                                            + "caller while PCC blobs exist in namespace(s): "
                                            + nonEmptyPccNamespaces
                                            + ". Please delete the PCC blobs in these namespaces "
                                            + "first.");
                        }
                    }
                    // Make a mutable copy so that updateSetBlobVisibilityConfigs can modify
                    // visibilityConfigs in-place.
                    visibilityConfigs = new ArrayList<>(visibilityConfigs);
                    PccEncapsulationUtil.updateSetBlobVisibilityConfigs(
                            packageName,
                            databaseName,
                            callingUid,
                            visibilityConfigs,
                            removedVisibilityConfigs);
                }

                List<InternalVisibilityConfig> prefixedVisibilityConfigs = rewriteVisibilityConfigs(
                        prefix, visibilityConfigs, removedVisibilityConfigs);
                for (int i = 0; i < prefixedVisibilityConfigs.size(); i++) {
                    // We are using schema type to represent blob's namespace in
                    // InternalVisibilityConfig.
                    mNamespaceCacheLocked.addToBlobNamespaceMap(prefix,
                            prefixedVisibilityConfigs.get(i).getSchemaType());
                }
                // Now removedVisibilityConfigs contains those existing schemas that has
                // all-default visibility settings, add deleted schemas. That's all we need to
                // remove.
                mBlobVisibilityStoreLocked.setVisibility(prefixedVisibilityConfigs,
                        callStatsBuilder);
                mBlobVisibilityStoreLocked.removeVisibility(removedVisibilityConfigs,
                        callStatsBuilder);
            } else {
                throw new UnsupportedOperationException(
                        "BLOB_STORAGE is not available on this AppSearch implementation.");
            }
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_SET_BLOB_VISIBILITY,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Returns the unprefixed blob namespaces from {@code unprefixedNamespaces} that currently
     * contain at least one blob in Icing for the specified package and database.
     *
     * @throws AppSearchException if retrieving blob infos from Icing fails.
     */
    @GuardedBy("mReadWriteLock")
    private @NonNull Set<String> getNonEmptyBlobNamespacesLocked(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull Set<String> unprefixedNamespaces)
            throws AppSearchException {
        String prefix = createPrefix(packageName, databaseName);
        // TODO(b/514734827): add an Icing API to retrieve blob infos for a subset of namespaces,
        // instead of getting all blob infos and doing extra filtering work here.
        BlobProto allBlobInfos = mIcingSearchEngineLocked.getAllBlobInfos();
        checkSuccess(allBlobInfos.getStatus());
        Set<String> nonEmptyNamespaces = new ArraySet<>();
        for (int i = 0; i < allBlobInfos.getBlobInfoProtosCount(); i++) {
            String prefixedNamespace =
                    allBlobInfos.getBlobInfoProtos(i).getBlobHandle().getNamespace();
            if (!prefixedNamespace.startsWith(prefix)) {
                continue;
            }
            String unprefixedNamespace = PrefixUtil.removePrefix(prefixedNamespace);
            if (unprefixedNamespaces.contains(unprefixedNamespace)) {
                nonEmptyNamespaces.add(unprefixedNamespace);
            }
        }
        return nonEmptyNamespaces;
    }

    /**
     * Returns whether PCC data encapsulation needs to be enforced for the data written by the
     * caller with {@code callingUid}, which is the case if it is enabled and the caller is a PCC
     * component.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    private boolean doesCallerRequirePccEnforcement(int callingUid) {
        return Flags.enablePccDataEncapsulation()
                && callingUid != InternalVisibilityConfig.INVALID_UID
                && PccEncapsulationUtil.isPccUid(mVisibilityCheckerLocked, callingUid);
    }

    /**
     * Returns whether the visibility of the given prefixed blob namespace was set by a PCC caller.
     *
     * <p>A blob namespace whose visibility has never been set has no visibility config, so it is
     * not a PCC blob namespace.
     */
    @GuardedBy("mReadWriteLock")
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    private boolean isPccBlobNamespace(@NonNull String prefixedNamespace) {
        if (mBlobVisibilityStoreLocked == null) {
            return false;
        }
        InternalVisibilityConfig config =
                mBlobVisibilityStoreLocked.getVisibility(prefixedNamespace);
        return config != null
                && PccEncapsulationUtil.isPccUid(mVisibilityCheckerLocked, config.getWriterUid());
    }

    /**
     * Resolves the given blob file name to a {@link File} object, verifying that it resides inside
     * the designated blob files directory to prevent path traversal attempts.
     *
     * @param fileName The name of the blob file to resolve.
     * @return The resolved {@link File} object.
     * @throws AppSearchException if a path traversal attempt is detected.
     * @throws IOException if an I/O error occurs while resolving canonical paths.
     */
    @NonNull
    @GuardedBy("mReadWriteLock")
    private File getSafeBlobFileLocked(@NonNull String fileName)
            throws AppSearchException, IOException {
        File blobFile = new File(mBlobFilesDir, fileName);
        String canonicalBlobFilePath = blobFile.getCanonicalPath();
        String canonicalBlobFilesDirPath = mBlobFilesDir.getCanonicalPath();
        if (!canonicalBlobFilesDirPath.endsWith(File.separator)) {
            canonicalBlobFilesDirPath += File.separator;
        }
        if (!canonicalBlobFilePath.startsWith(canonicalBlobFilesDirPath)) {
            throw new AppSearchException(
                    AppSearchResult.RESULT_SECURITY_ERROR,
                    "Path traversal detected in blob file name: " + fileName);
        }
        return blobFile;
    }

    /**
     * Retrieves the {@link ParcelFileDescriptor} from a {@link BlobProto}.
     *
     * <p>This method handles retrieving the actual file descriptor from the provided
     * {@link BlobProto}, taking into account whether AppSearch manages blob files directly.
     * If AppSearch manages blob files ({@code Flags.enableAppSearchManageBlobFiles()} is true),
     * it opens the file using the file name from the {@link BlobProto}. Otherwise, it retrieves
     * the file descriptor directly from the {@link BlobProto}.
     *
     * @return The {@link ParcelFileDescriptor} for the blob.
     * @throws AppSearchException if the {@link BlobProto}'s status indicates an error.
     * @throws IOException        if there is an error opening the file, such as the file not
     *                            being found.
     */
    @GuardedBy("mReadWriteLock")
    private ParcelFileDescriptor retrieveFileDescriptorLocked(
            BlobProto blobProto, int mode) throws AppSearchException, IOException {
        checkSuccess(blobProto.getStatus());
        if (Flags.enableAppSearchManageBlobFiles()) {
            File blobFile = getSafeBlobFileLocked(blobProto.getFileName());
            return ParcelFileDescriptor.open(blobFile, mode);
        } else {
            return ParcelFileDescriptor.adoptFd(blobProto.getFileDescriptor());
        }
    }

    /**
     * Checks that a new document can be added to the given packageName with the given serialized
     * size without violating our {@link LimitConfig}.
     *
     * @throws AppSearchException with a code of {@link AppSearchResult#RESULT_OUT_OF_SPACE} if the
     *                            limits are violated by the new document.
     */
    @GuardedBy("mReadWriteLock")
    private void enforceLimitConfigLocked(String packageName, String newDocUri, int newDocSize,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        // Limits check: size of document
        if (newDocSize > mConfig.getMaxDocumentSizeBytes()) {
            throw new AppSearchException(
                    AppSearchResult.RESULT_OUT_OF_SPACE,
                    "Document \"" + newDocUri + "\" for package \"" + packageName
                            + "\" serialized to " + newDocSize + " bytes, which exceeds "
                            + "limit of " + mConfig.getMaxDocumentSizeBytes() + " bytes");
        }

        mDocumentLimiterLocked.enforceDocumentCountLimit(
                packageName,
                () -> getRawStorageInfoProto(callStatsBuilder).getDocumentStorageInfo()
                        .getNamespaceStorageInfoList());
    }

    /**
     * Retrieves a document from the AppSearch index by namespace and document ID from any
     * application the caller is allowed to view
     *
     * <p>This method will handle both Icing engine errors as well as permission errors by
     * throwing an obfuscated RESULT_NOT_FOUND exception. This is done so the caller doesn't
     * receive information on whether or not a file they are not allowed to access exists or not.
     * This is different from the behavior of {@link #getDocument}.
     *
     * @param packageName       The package that owns this document.
     * @param databaseName      The databaseName this document resides in.
     * @param namespace         The namespace this document resides in.
     * @param id                The ID of the document to get.
     * @param typePropertyPaths A map of schema type to a list of property paths to return in the
     *                          result.
     * @param callerAccess      Visibility access info of the calling app
     * @return The Document contents
     * @throws AppSearchException on IcingSearchEngine error or invalid permissions
     */
    public @NonNull GenericDocument globalGetDocument(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String namespace,
            @NonNull String id,
            @NonNull Map<String, List<String>> typePropertyPaths,
            @NonNull CallerAccess callerAccess,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            // We retrieve the document before checking for access, as we do not know which
            // schema the document is under. Schema is required for checking access
            DocumentProto documentProto;
            try {
                documentProto = getDocumentProtoByIdLocked(packageName, databaseName,
                        namespace, id, typePropertyPaths, callStatsBuilder);

                if (!VisibilityUtil.isSchemaSearchableByCaller(
                        callerAccess,
                        packageName,
                        documentProto.getSchema(),
                        mDocumentVisibilityStoreLocked,
                        mVisibilityCheckerLocked)) {
                    throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND);
                }
            } catch (AppSearchException e) {
                // Not passing cause in AppSearchException as that violates privacy guarantees as
                // user could differentiate between document not existing and not having access.
                throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                        "Document (" + namespace + ", " + id + ") not found.");
            }

            String prefix = createPrefix(packageName, databaseName);
            return GenericDocumentToProtoConverter.toGenericDocument(documentProto,
                    prefix, mSchemaCacheLocked, mConfig);
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GLOBAL_GET_DOCUMENT_BY_ID,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Retrieves a document from the AppSearch index by namespace and document ID.
     *
     * <p>This method belongs to query group.
     *
     * @param packageName       The package that owns this document.
     * @param databaseName      The databaseName this document resides in.
     * @param namespace         The namespace this document resides in.
     * @param id                The ID of the document to get.
     * @param typePropertyPaths A map of schema type to a list of property paths to return in the
     *                          result.
     * @return The Document contents
     * @throws AppSearchException on IcingSearchEngine error.
     */
    public @NonNull GenericDocument getDocument(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String namespace,
            @NonNull String id,
            @NonNull Map<String, List<String>> typePropertyPaths,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            DocumentProto documentProto = getDocumentProtoByIdLocked(packageName, databaseName,
                    namespace, id, typePropertyPaths, callStatsBuilder);

            String prefix = createPrefix(packageName, databaseName);
            // The schema type map cannot be null at this point. It could only be null if no
            // schema had ever been set for that prefix. Given we have retrieved a document from
            // the index, we know a schema had to have been set.
            return GenericDocumentToProtoConverter.toGenericDocument(documentProto,
                    prefix, mSchemaCacheLocked, mConfig);
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_DOCUMENT,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Retrieves a list document from the AppSearch index by namespace and document ID.
     *
     * <p>This method belongs to query group.
     *
     * @param packageName       The package that owns this document.
     * @param databaseName      The databaseName this document resides in.
     * @param request           The request configuration for BatchGet.
     * @param callerAccess      The information about caller. Visibility will be checked if
     *                          it is not NULL. This indicates it is a global get call.
     *
     * @return The Document contents in a {@link AppSearchBatchResult}.
     */
    public @NonNull AppSearchBatchResult<String, GenericDocument> batchGetDocuments(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull GetByDocumentIdRequest request,
            @Nullable CallerAccess callerAccess,
            CallStats.@Nullable Builder callStatsBuilder) {
        AppSearchBatchResult.Builder<String, GenericDocument> resultBuilder =
                new AppSearchBatchResult.Builder<>();

        // If the id list is empty, we can just return directly.
        if (request.getIds().isEmpty()) {
            return resultBuilder.build();
        }

        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }

            BatchGetResultProto batchGetResultProto = batchGetDocumentProtoByIdLocked(
                    packageName, databaseName, request, callStatsBuilder);

            for (int i = 0; i < batchGetResultProto.getGetResultProtosCount(); ++i) {
                GetResultProto getResultProto = batchGetResultProto.getGetResultProtos(i);
                String id = getResultProto.getUri();
                try {
                    checkSuccess(getResultProto.getStatus());

                    // Check if the schema is visible to the caller. This is only done if
                    // callerAccess is not null.
                    // TODO(b/404643381) We can cache the results and use those if we have seen
                    //  the same schema before.
                    if (callerAccess != null
                            && !VisibilityUtil.isSchemaSearchableByCaller(
                            callerAccess,
                            packageName,
                            getResultProto.getDocument().getSchema(),
                            mDocumentVisibilityStoreLocked,
                            mVisibilityCheckerLocked)) {
                        throw new AppSearchException(AppSearchResult.RESULT_NOT_FOUND);
                    }

                    String prefix = createPrefix(packageName, databaseName);
                    // The schema type map cannot be null at this point. It could only be null if no
                    // schema had ever been set for that prefix. Given we have retrieved a document
                    // from the index, we know a schema had to have been set.
                    GenericDocument doc = GenericDocumentToProtoConverter.toGenericDocument(
                            getResultProto.getDocument(), prefix, mSchemaCacheLocked, mConfig);

                    resultBuilder.setSuccess(id, doc);
                } catch (Throwable t) {
                    // After PCC-encapsulation is enabled, this could happen with both global and
                    // local gets (if non-PCC component of a package is trying to access its
                    // package's PCC-written data)
                    if (callerAccess != null) {
                        // Not passing cause in AppSearchException as that violates privacy
                        // guarantees as user could differentiate between document not existing
                        // and not having access.
                        resultBuilder.setResult(id,
                                new AppSearchException(AppSearchResult.RESULT_NOT_FOUND,
                                        "Document ("
                                                + request.getNamespace() + ", " + id
                                                + ") not found.").toAppSearchResult());
                    } else {
                        resultBuilder.setResult(id, throwableToFailedResult(t));
                    }
                }
            }

            return resultBuilder.build();
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_DOCUMENTS,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    private GetResultSpecProto createGetResultSpecProto(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String namespace,
            @NonNull Map<String, List<String>> typePropertyPaths,
            @Nullable Set<String> ids) {
        String prefix = createPrefix(packageName, databaseName);
        List<TypePropertyMask.Builder> nonPrefixedPropertyMaskBuilders =
                TypePropertyPathToProtoConverter
                        .toTypePropertyMaskBuilderList(typePropertyPaths);
        List<TypePropertyMask> prefixedPropertyMasks =
                new ArrayList<>(nonPrefixedPropertyMaskBuilders.size());
        for (int i = 0; i < nonPrefixedPropertyMaskBuilders.size(); ++i) {
            String nonPrefixedType = nonPrefixedPropertyMaskBuilders.get(i).getSchemaType();
            String prefixedType = nonPrefixedType;
            if (!nonPrefixedType.equals(
                    GetByDocumentIdRequest.PROJECTION_SCHEMA_TYPE_WILDCARD)) {
                // Append prefix if it is not a wildcard.
                prefixedType = prefix + nonPrefixedType;
            }
            prefixedPropertyMasks.add(
                    nonPrefixedPropertyMaskBuilders.get(i).setSchemaType(prefixedType).build());
        }

        GetResultSpecProto.Builder resultSpecProtoBuilder = GetResultSpecProto.newBuilder()
                .setNamespaceRequested(namespace)
                .addAllTypePropertyMasks(prefixedPropertyMasks);

        // For old getDocumentProtoByIdLocked, we don't need to set the ids in the request.
        // So we don't pass the ids in from there.
        if (ids != null && !ids.isEmpty()) {
            resultSpecProtoBuilder.addAllIds(ids);
        }

        return resultSpecProtoBuilder.build();
    }

    /**
     * Returns a DocumentProto from Icing.
     *
     * @param packageName       The package that owns this document.
     * @param databaseName      The databaseName this document resides in.
     * @param namespace         The namespace this document resides in.
     * @param id                The ID of the document to get.
     * @param typePropertyPaths A map of schema type to a list of property paths to return in the
     *                          result.
     * @return the DocumentProto object
     * @throws AppSearchException on IcingSearchEngine error
     */
    @GuardedBy("mReadWriteLock")
    // We only log getResultProto.toString() in fullPii trace for debugging.
    @SuppressWarnings("LiteProtoToString")
    private @NonNull DocumentProto getDocumentProtoByIdLocked(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String namespace,
            @NonNull String id,
            @NonNull Map<String, List<String>> typePropertyPaths,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        String finalNamespace = createPrefix(packageName, databaseName) + namespace;
        GetResultSpecProto getResultSpec = createGetResultSpecProto(
                packageName, databaseName, finalNamespace, typePropertyPaths, /*ids=*/ null);

        if (LogUtil.isPiiTraceEnabled()) {
            LogUtil.piiTrace(
                    TAG, "getDocument, request", finalNamespace + ", " + id + "," + getResultSpec);
        }
        GetResultProto getResultProto =
                mIcingSearchEngineLocked.get(finalNamespace, id, getResultSpec);
        LogUtil.piiTrace(TAG, "getDocument, response", getResultProto.getStatus(), getResultProto);
        if (callStatsBuilder != null) {
            callStatsBuilder
                    .addGetVmLatencyMillis(getResultProto.getGetVmLatencyMs())
                    .addIcingSearchEngineRequestBytes(
                            getResultProto.getRequestBytes())
                    .addIcingSearchEngineResponseBytes(
                            getResultProto.getResponseBytes());
        }
        checkSuccess(getResultProto.getStatus());

        return getResultProto.getDocument();
    }

    /*
     * Returns a BatchGetResultProto from Icing. It contains GetResultProto for each id.
     */
    @GuardedBy("mReadWriteLock")
    @SuppressWarnings("LiteProtoToString")
    private @NonNull BatchGetResultProto batchGetDocumentProtoByIdLocked(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull GetByDocumentIdRequest request,
            CallStats.@Nullable Builder callStatsBuilder) {
        String finalNamespace = createPrefix(packageName, databaseName) + request.getNamespace();
        GetResultSpecProto getResultSpec = createGetResultSpecProto(
                packageName, databaseName, finalNamespace,
                request.getProjections(), request.getIds());

        LogUtil.piiTrace(
                TAG, "getDocument, request", getResultSpec);
        BatchGetResultProto batchGetResultProto =
                mIcingSearchEngineLocked.batchGet(getResultSpec);
        if (callStatsBuilder != null) {
            callStatsBuilder
                    .addGetVmLatencyMillis(batchGetResultProto.getGetVmLatencyMs())
                    .addIcingSearchEngineRequestBytes(
                            batchGetResultProto.getRequestBytes())
                    .addIcingSearchEngineResponseBytes(
                            batchGetResultProto.getResponseBytes());
        }
        LogUtil.piiTrace(TAG, "getDocument, response",
                batchGetResultProto.getStatus(),
                batchGetResultProto);

        return batchGetResultProto;
    }

    /**
     * Executes a query against the AppSearch index and returns results.
     *
     * <p>This method belongs to query group.
     *
     * <p>When PCC data encapsulation is enabled, the schema types that the caller is not allowed to
     * access, as verified through {@code callerAccess} and the {@link VisibilityChecker}, are
     * excluded from the query.
     *
     * @param packageName     The package name that is performing the query.
     * @param databaseName    The databaseName this query for.
     * @param queryExpression Query String to search.
     * @param searchSpec      Spec for setting filters, raw query etc.
     * @param callerAccess    Visibility access info of the calling app, or {@code null} for
     *                        internal queries that are not restricted by visibility.
     * @param queryStatsBuilder Optional builder for QueryStats.
     * @return The results of performing this search. It may contain an empty list of results if
     * no documents matched the query.
     * @throws AppSearchException on IcingSearchEngine error.
     */
    public @NonNull SearchResultPage query(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String queryExpression,
            @NonNull SearchSpec searchSpec,
            @Nullable CallerAccess callerAccess,
            QueryStats.@Nullable Builder queryStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();

        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (queryStatsBuilder != null) {
                queryStatsBuilder
                        .setSearchSourceLogTag(searchSpec.getSearchSourceLogTag())
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled())
                        .setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked)
                        .addJavaLockAcquisitionLatencyMillis(
                                (int) (javaLockAcquisitionEndTimeMillis
                                        - totalLatencyStartMillis));
            }
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            throwIfClosedLocked();

            List<String> filterPackageNames = searchSpec.getFilterPackageNames();
            if (!filterPackageNames.isEmpty() && !filterPackageNames.contains(packageName)) {
                // Client wanted to query over some packages that weren't its own. This isn't
                // allowed through local query so we can return early with no results.
                if (queryStatsBuilder != null) {
                    queryStatsBuilder.setStatusCode(RESULT_SECURITY_ERROR);
                }
                return new SearchResultPage();
            }

            String prefix = createPrefix(packageName, databaseName);
            SearchSpecToProtoConverter searchSpecToProtoConverter =
                    new SearchSpecToProtoConverter(queryExpression, searchSpec,
                            Collections.singleton(prefix), mNamespaceCacheLocked,
                            mSchemaCacheLocked, mConfig);
            if (callerAccess != null
                    && (Flags.enablePccDataEncapsulation()
                            || Flags.enableSchemaVisibleToPackageWithTags())) {
                // Before PCC data encapsulation and tag-scoped package visibility, the owning
                // package can always query its own documents. With either enabled, self-access is
                // verified by the VisibilityChecker.
                searchSpecToProtoConverter.removeInaccessibleSchemaFilter(
                        callerAccess, mDocumentVisibilityStoreLocked, mVisibilityCheckerLocked);
            }
            if (searchSpecToProtoConverter.hasNothingToSearch()) {
                // there is nothing to search over given their search filters, so we can return an
                // empty SearchResult and skip sending request to Icing.
                return new SearchResultPage();
            }

            SearchResultPage searchResultPage =
                    doQueryLocked(
                            searchSpecToProtoConverter,
                            queryStatsBuilder,
                            callStatsBuilder);
            addNextPageToken(packageName, searchResultPage.getNextPageToken());
            return searchResultPage;
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_SEARCH,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
            if (queryStatsBuilder != null) {
                queryStatsBuilder.setTotalLatencyMillis(
                        (int) (SystemClock.elapsedRealtime() - totalLatencyStartMillis));
            }
        }
    }

    /**
     * Executes a global query, i.e. over all permitted prefixes, against the AppSearch index and
     * returns results.
     *
     * <p>This method belongs to query group.
     *
     * @param queryExpression Query String to search.
     * @param searchSpec      Spec for setting filters, raw query etc.
     * @param callerAccess    Visibility access info of the calling app
     * @param queryStatsBuilder Optional builder for QueryStats.
     * @return The results of performing this search. It may contain an empty list of results if
     * no documents matched the query.
     * @throws AppSearchException on IcingSearchEngine error.
     */
    public @NonNull SearchResultPage globalQuery(
            @NonNull String queryExpression,
            @NonNull SearchSpec searchSpec,
            @NonNull CallerAccess callerAccess,
            QueryStats.@Nullable Builder queryStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();

        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (queryStatsBuilder != null) {
                queryStatsBuilder
                        .setSearchSourceLogTag(searchSpec.getSearchSourceLogTag())
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled())
                        .setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked)
                        .addJavaLockAcquisitionLatencyMillis(
                                (int) (javaLockAcquisitionEndTimeMillis
                                        - totalLatencyStartMillis));
            }
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            throwIfClosedLocked();

            long aclLatencyStartMillis = SystemClock.elapsedRealtime();

            // The two scenarios where we want to limit package filters are if the outer
            // SearchSpec has package filters and there is no JoinSpec, or if both outer and
            // nested SearchSpecs have package filters. If outer SearchSpec has no package
            // filters or the nested SearchSpec has no package filters, then we pass the key set of
            // documentNamespace map of mNamespaceCachedLocked to the SearchSpecToProtoConverter,
            // signifying that there is a SearchSpec that wants to query every visible package.
            Set<String> packageFilters = new ArraySet<>();
            if (!searchSpec.getFilterPackageNames().isEmpty()) {
                JoinSpec joinSpec = searchSpec.getJoinSpec();
                if (joinSpec == null) {
                    packageFilters.addAll(searchSpec.getFilterPackageNames());
                } else if (!joinSpec.getNestedSearchSpec()
                        .getFilterPackageNames().isEmpty()) {
                    packageFilters.addAll(searchSpec.getFilterPackageNames());
                    packageFilters.addAll(joinSpec.getNestedSearchSpec().getFilterPackageNames());
                }
            }

            // Convert package filters to prefix filters
            Set<String> prefixFilters = new ArraySet<>();
            if (packageFilters.isEmpty()) {
                // Client didn't restrict their search over packages. Try to query over all
                // packages/prefixes
                prefixFilters = mNamespaceCacheLocked.getAllDocumentPrefixes();
            } else {
                // Client did restrict their search over packages. Only include the prefixes that
                // belong to the specified packages.
                for (String prefix : mNamespaceCacheLocked.getAllDocumentPrefixes()) {
                    String packageName = getPackageName(prefix);
                    if (packageFilters.contains(packageName)) {
                        prefixFilters.add(prefix);
                    }
                }
            }
            SearchSpecToProtoConverter searchSpecToProtoConverter =
                    new SearchSpecToProtoConverter(queryExpression, searchSpec, prefixFilters,
                            mNamespaceCacheLocked, mSchemaCacheLocked, mConfig);
            // Remove those inaccessible schemas.
            searchSpecToProtoConverter.removeInaccessibleSchemaFilter(
                    callerAccess, mDocumentVisibilityStoreLocked, mVisibilityCheckerLocked);
            if (searchSpecToProtoConverter.hasNothingToSearch()) {
                // there is nothing to search over given their search filters, so we can return an
                // empty SearchResult and skip sending request to Icing.
                return new SearchResultPage();
            }
            if (queryStatsBuilder != null) {
                queryStatsBuilder.setAclCheckLatencyMillis(
                        (int) (SystemClock.elapsedRealtime() - aclLatencyStartMillis));
            }
            SearchResultPage searchResultPage =
                    doQueryLocked(
                            searchSpecToProtoConverter,
                            queryStatsBuilder,
                            callStatsBuilder);
            addNextPageToken(
                    callerAccess.getCallingPackageName(), searchResultPage.getNextPageToken());
            return searchResultPage;
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GLOBAL_SEARCH,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();

            if (queryStatsBuilder != null) {
                queryStatsBuilder.setTotalLatencyMillis(
                        (int) (SystemClock.elapsedRealtime() - totalLatencyStartMillis));
            }
        }
    }

    @GuardedBy("mReadWriteLock")
    private SearchResultPage doQueryLocked(
            @NonNull SearchSpecToProtoConverter searchSpecToProtoConverter,
            QueryStats.@Nullable Builder sStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        // Rewrite the given SearchSpec into SearchSpecProto, ResultSpecProto and ScoringSpecProto.
        // All processes are counted in rewriteSearchSpecLatencyMillis
        long rewriteSearchSpecLatencyStartMillis = SystemClock.elapsedRealtime();
        SearchSpecProto finalSearchSpec = searchSpecToProtoConverter.toSearchSpecProto(
                mLaunchVmFeatures.isVmEnabled());
        ResultSpecProto finalResultSpec = searchSpecToProtoConverter.toResultSpecProto(
                mNamespaceCacheLocked, mSchemaCacheLocked, mLaunchVmFeatures.isVmEnabled());
        ScoringSpecProto scoringSpec = searchSpecToProtoConverter.toScoringSpecProto();
        if (sStatsBuilder != null) {
            sStatsBuilder.setRewriteSearchSpecLatencyMillis((int)
                    (SystemClock.elapsedRealtime() - rewriteSearchSpecLatencyStartMillis));
        }

        // Send request to Icing.
        SearchResultProto searchResultProto = searchInIcingLocked(
                finalSearchSpec, finalResultSpec, scoringSpec, sStatsBuilder, callStatsBuilder);

        long rewriteSearchResultLatencyStartMillis = SystemClock.elapsedRealtime();
        // Rewrite search result before we return.
        Set<String> resultSchemas = new ArraySet<>();
        SearchResultPage searchResultPage = SearchResultToProtoConverter
                .toSearchResultPage(searchResultProto, mSchemaCacheLocked, mConfig, resultSchemas);
        if (sStatsBuilder != null) {
            sStatsBuilder.setRewriteSearchResultLatencyMillis(
                    (int) (SystemClock.elapsedRealtime()
                            - rewriteSearchResultLatencyStartMillis))
                    .addGetVmLatencyMillis(searchResultProto.getGetVmLatencyMs())
                    .setResultSchemas(resultSchemas);
        }
        return searchResultPage;
    }

    @GuardedBy("mReadWriteLock")
    // We only log searchSpec, scoringSpec and resultSpec in fullPii trace for debugging.
    @SuppressWarnings("LiteProtoToString")
    private SearchResultProto searchInIcingLocked(
            @NonNull SearchSpecProto searchSpec,
            @NonNull ResultSpecProto resultSpec,
            @NonNull ScoringSpecProto scoringSpec,
            QueryStats.@Nullable Builder queryStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        if (LogUtil.isPiiTraceEnabled()) {
            LogUtil.piiTrace(
                    TAG,
                    "search, request",
                    searchSpec.getQuery(),
                    searchSpec + ", " + scoringSpec + ", " + resultSpec);
        }
        SearchResultProto searchResultProto = mIcingSearchEngineLocked.search(
                searchSpec, scoringSpec, resultSpec);
        if (callStatsBuilder != null) {
            callStatsBuilder
                    .addGetVmLatencyMillis(searchResultProto.getGetVmLatencyMs())
                    .addIcingSearchEngineRequestBytes(
                            searchResultProto.getRequestBytes())
                    .addIcingSearchEngineResponseBytes(
                            searchResultProto.getResponseBytes());
        }
        LogUtil.piiTrace(
                TAG, "search, response", searchResultProto.getResultsCount(), searchResultProto);
        checkSuccess(searchResultProto.getStatus());
        if (queryStatsBuilder != null) {
            queryStatsBuilder.setFirstNativeCallLatency(
                    searchResultProto.getQueryStats().getLatencyMs());
        }

        long nextPageToken = searchResultProto.getNextPageToken();
        if (nextPageToken != SearchResultPage.EMPTY_PAGE_TOKEN
                && searchResultProto.getResultsCount() > 0
                && searchResultProto.getResultsCount() < resultSpec.getNumPerPage()) {
            // Did not get a full page of results in the initial search. Do getNextPage until we
            // get a full result page, hit maxAccumulatedResultBytes limit, or we run out of
            // results.
            SearchResultProto.Builder finalSearchResultProtoBuilder =
                    SearchResultProto.newBuilder(searchResultProto);
            int initialResultBytes = searchResultProto.getResponseBytes();
            retrieveMoreResultsLocked(
                    nextPageToken,
                    /* remainingResultCount= */ resultSpec.getNumPerPage()
                            - searchResultProto.getResultsCount(),
                    initialResultBytes,
                    finalSearchResultProtoBuilder,
                    queryStatsBuilder,
                    callStatsBuilder);
            searchResultProto = finalSearchResultProtoBuilder.build();
        }
        if (queryStatsBuilder != null) {
            queryStatsBuilder.setStatusCode(statusProtoToResultCode(searchResultProto.getStatus()));
            if (searchSpec.hasJoinSpec()) {
                queryStatsBuilder.setJoinType(
                        AppSearchSchema.StringPropertyConfig.JOINABLE_VALUE_TYPE_QUALIFIED_ID);
            }
            AppSearchLoggerHelper.copyNativeStats(searchResultProto.getQueryStats(),
                    queryStatsBuilder);
        }
        checkSuccess(searchResultProto.getStatus());
        return searchResultProto;
    }

    /**
     * Calls native getNextPage to retrieve more results until remaining result count is 0 or
     * there are no more results left for the query. The results retrieved are added into
     * {@code searchResultProtoBuilder}.
     */
    private void retrieveMoreResultsLocked(long nextPageToken, int remainingResultCount,
            int initialResultBytes,
            SearchResultProto.@NonNull Builder searchResultProtoBuilder,
            QueryStats.@Nullable Builder queryStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        int numAdditionalPages = 0;
        int totalAdditionalResults = 0;
        long additionalPageRetrievalLatencyStartMillis = SystemClock.elapsedRealtime();

        int accumulatedResultBytes = initialResultBytes;
        int maxAccumulatedResultBytes = mConfig.getMaxAccumulatedResultBytes();

        while (nextPageToken != SearchResultPage.EMPTY_PAGE_TOKEN
                && remainingResultCount > 0
                && (!Flags.enableClientSidePagination()
                        || accumulatedResultBytes < maxAccumulatedResultBytes)) {
            GetNextPageRequestProto getNextPageRequest = GetNextPageRequestProto.newBuilder()
                    .setNextPageToken(nextPageToken)
                    .setMaxResultsToRetrieveFromPage(remainingResultCount)
                    .build();
            LogUtil.piiTrace(TAG, "getNextPage, request", getNextPageRequest);
            SearchResultProto nextResultPageProto = mIcingSearchEngineLocked.getNextPage(
                    getNextPageRequest);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(nextResultPageProto.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                nextResultPageProto.getRequestBytes())
                        .addIcingSearchEngineResponseBytes(
                                nextResultPageProto.getResponseBytes());
            }
            LogUtil.piiTrace(
                    TAG,
                    "getNextPage, response",
                    nextResultPageProto.getResultsCount(),
                    nextResultPageProto);
            checkSuccess(nextResultPageProto.getStatus());

            accumulatedResultBytes += nextResultPageProto.getResponseBytes();
            ++numAdditionalPages;
            nextPageToken = nextResultPageProto.getNextPageToken();
            mergeSearchResultProtos(nextResultPageProto, searchResultProtoBuilder);
            if (nextResultPageProto.getResultsCount() == 0) {
                Log.e(TAG, "Got additional page with 0 results during search. This should"
                        + " never happen normally. GetNextPage status code: "
                        + nextResultPageProto.getStatus().getCode());
                break;
            }
            totalAdditionalResults += nextResultPageProto.getResultsCount();
            remainingResultCount -= nextResultPageProto.getResultsCount();
        }

        if (queryStatsBuilder != null) {
            // TODO(b/421230879): Restructure QueryStats to record full stats for GetNextPage calls.
            queryStatsBuilder.setAdditionalPageCount(numAdditionalPages);
            queryStatsBuilder.setAdditionalPagesReturnedResultCount(totalAdditionalResults);
            queryStatsBuilder.setAdditionalPageRetrievalLatencyMillis(
                    (int) (SystemClock.elapsedRealtime()
                            - additionalPageRetrievalLatencyStartMillis));
        }
    }

    /**
     * Merges the results from {@code searchResultProto} into {@code finalSearchResultProtoBuilder}.
     */
    private static void mergeSearchResultProtos(
            @NonNull SearchResultProto searchResultProto,
            SearchResultProto.@NonNull Builder finalSearchResultProtoBuilder) {
        QueryStatsProto previousStats = finalSearchResultProtoBuilder.getQueryStats();
        QueryStatsProto newStats = searchResultProto.getQueryStats();
        QueryStatsProto mergedStats = QueryStatsProto.newBuilder(previousStats)
                .setNumResultsReturnedCurrentPage(
                        finalSearchResultProtoBuilder.getResultsCount()
                                + searchResultProto.getResultsCount())
                .setNumResultsWithSnippets(previousStats.getNumResultsWithSnippets()
                        + newStats.getNumResultsWithSnippets())
                .setLatencyMs(previousStats.getLatencyMs() + newStats.getLatencyMs())
                .setRankingLatencyMs(
                        previousStats.getRankingLatencyMs() + newStats.getRankingLatencyMs())
                .setDocumentRetrievalLatencyMs(previousStats.getDocumentRetrievalLatencyMs()
                        + newStats.getDocumentRetrievalLatencyMs())
                .setLockAcquisitionLatencyMs(previousStats.getLockAcquisitionLatencyMs()
                        + newStats.getLockAcquisitionLatencyMs())
                .setNativeToJavaJniLatencyMs(previousStats.getNativeToJavaJniLatencyMs()
                        + newStats.getNativeToJavaJniLatencyMs())
                .setJavaToNativeJniLatencyMs(previousStats.getJavaToNativeJniLatencyMs()
                        + newStats.getJavaToNativeJniLatencyMs())
                .setJoinLatencyMs(
                        previousStats.getJoinLatencyMs() + newStats.getJoinLatencyMs())
                .setNumJoinedResultsReturnedCurrentPage(
                        previousStats.getNumJoinedResultsReturnedCurrentPage()
                                + newStats.getNumJoinedResultsReturnedCurrentPage())
                .setPageTokenType(newStats.getPageTokenType())
                .setNumResultStatesEvicted(previousStats.getNumResultStatesEvicted()
                        + newStats.getNumResultStatesEvicted())
                .build();

        finalSearchResultProtoBuilder
                .setStatus(searchResultProto.getStatus())
                .addAllResults(searchResultProto.getResultsList())
                .setNextPageToken(searchResultProto.getNextPageToken())
                .setPageTokenNotFound(searchResultProto.getPageTokenNotFound())
                .setQueryStats(mergedStats);
    }

    /**
     * Generates suggestions based on the given search prefix.
     *
     * <p>This method belongs to query group.
     *
     * <p>When PCC data encapsulation is enabled, the schema types that the caller is not allowed to
     * access, as verified through {@code callerAccess} and the {@link VisibilityChecker}, are
     * excluded when generating suggestions.
     *
     * @param packageName               The package name that is performing the query.
     * @param databaseName              The databaseName this query for.
     * @param suggestionQueryExpression The non-empty query expression used to be completed.
     * @param searchSuggestionSpec      Spec for setting filters.
     * @param callerAccess              Visibility access info of the calling app.
     * @return a List of {@link SearchSuggestionResult}. The returned {@link SearchSuggestionResult}
     *      are order by the number of {@link SearchResult} you could get
     *      by using that suggestion in {@link #query}.
     * @throws AppSearchException if the suggestionQueryExpression is empty.
     */
    public @NonNull List<SearchSuggestionResult> searchSuggestion(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String suggestionQueryExpression,
            @NonNull SearchSuggestionSpec searchSuggestionSpec,
            @NonNull CallerAccess callerAccess,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            if (suggestionQueryExpression.isEmpty()) {
                throw new AppSearchException(
                        AppSearchResult.RESULT_INVALID_ARGUMENT,
                        "suggestionQueryExpression cannot be empty.");
            }
            if (searchSuggestionSpec.getMaximumResultCount()
                    > mConfig.getMaxSuggestionCount()) {
                throw new AppSearchException(
                        AppSearchResult.RESULT_INVALID_ARGUMENT,
                        "Trying to get " + searchSuggestionSpec.getMaximumResultCount()
                                + " suggestion results, which exceeds limit of "
                                + mConfig.getMaxSuggestionCount());
            }

            String prefix = createPrefix(packageName, databaseName);
            SearchSuggestionSpecToProtoConverter searchSuggestionSpecToProtoConverter =
                    new SearchSuggestionSpecToProtoConverter(suggestionQueryExpression,
                            searchSuggestionSpec,
                            Collections.singleton(prefix),
                            mNamespaceCacheLocked,
                            mSchemaCacheLocked);
            if (Flags.enablePccDataEncapsulation()
                    || Flags.enableSchemaVisibleToPackageWithTags()) {
                // Remove inaccessible schema types after verifying through the Visibility checker.
                searchSuggestionSpecToProtoConverter.removeInaccessibleSchemaFilters(
                        callerAccess, mDocumentVisibilityStoreLocked, mVisibilityCheckerLocked);
            }

            if (searchSuggestionSpecToProtoConverter.hasNothingToSearch()) {
                // there is nothing to search over given their search filters, so we can return an
                // empty SearchResult and skip sending request to Icing.
                return new ArrayList<>();
            }

            SuggestionSpecProto suggestionSpecProto =
                    searchSuggestionSpecToProtoConverter.toSearchSuggestionSpecProto();
            SuggestionResponse response = mIcingSearchEngineLocked.searchSuggestions(
                    suggestionSpecProto);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(response.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                response.getRequestBytes())
                        .addIcingSearchEngineResponseBytes(
                                response.getResponseBytes());
            }
            checkSuccess(response.getStatus());
            List<SearchSuggestionResult> suggestions =
                    new ArrayList<>(response.getSuggestionsCount());
            for (int i = 0; i < response.getSuggestionsCount(); i++) {
                suggestions.add(new SearchSuggestionResult.Builder()
                        .setSuggestedResult(response.getSuggestions(i).getQuery())
                        .build());
            }
            return suggestions;
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_SEARCH_SUGGESTION,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Returns a mapping of package names to all the databases owned by that package.
     *
     * <p>This method is inefficient to call repeatedly.
     */
    public @NonNull Map<String, Set<String>> getPackageToDatabases() {
        mReadWriteLock.readLock().lock();
        try {
            Map<String, Set<String>> packageToDatabases = new ArrayMap<>();
            for (String prefix : mSchemaCacheLocked.getAllPrefixes()) {
                String packageName = getPackageName(prefix);

                Set<String> databases = packageToDatabases.get(packageName);
                if (databases == null) {
                    databases = new ArraySet<>();
                    packageToDatabases.put(packageName, databases);
                }

                String databaseName = getDatabaseName(prefix);
                databases.add(databaseName);
            }

            return packageToDatabases;
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Fetches the next page of results of a previously executed query. Results can be empty if
     * next-page token is invalid or all pages have been returned.
     *
     * <p>This method belongs to query group.
     *
     * @param packageName   Package name of the caller.
     * @param nextPageToken The token of pre-loaded results of previously executed query.
     * @return The next page of results of previously executed query.
     * @throws AppSearchException on IcingSearchEngine error or if can't advance on nextPageToken.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public @NonNull SearchResultPage getNextPage(
            @NonNull String packageName,
            long nextPageToken,
            int maxResults,
            QueryStats.@Nullable Builder queryStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();

        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }
            if (queryStatsBuilder != null) {
                queryStatsBuilder.addJavaLockAcquisitionLatencyMillis(
                                (int) (javaLockAcquisitionEndTimeMillis
                                        - totalLatencyStartMillis))
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled())
                        .setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }

            LogUtil.piiTrace(TAG, "getNextPage, request", nextPageToken);
            checkNextPageToken(packageName, nextPageToken);
            SearchResultProto searchResultProto;
            if (nextPageToken != SearchResultPage.EMPTY_PAGE_TOKEN) {
                if (Flags.enableClientSidePagination()) {
                    searchResultProto =
                            mIcingSearchEngineLocked.getNextPage(
                                    GetNextPageRequestProto.newBuilder()
                                            .setNextPageToken(nextPageToken)
                                            .setMaxResultsToRetrieveFromPage(maxResults)
                                            .build());
                } else {
                    searchResultProto = mIcingSearchEngineLocked.getNextPage(nextPageToken);
                }
            } else {
                // If it is an empty page token, then avoid sending it to Icing to save a JNI call.
                searchResultProto = SearchResultProto.newBuilder()
                        .setStatus(StatusProto.newBuilder().setCode(StatusProto.Code.OK).build())
                        .setNextPageToken(SearchResultPage.EMPTY_PAGE_TOKEN)
                        .build();
            }
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(searchResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                searchResultProto.getRequestBytes())
                        .addIcingSearchEngineResponseBytes(
                                searchResultProto.getResponseBytes());
            }
            LogUtil.piiTrace(
                    TAG,
                    "getNextPage, response",
                    searchResultProto.getResultsCount(),
                    searchResultProto);
            checkSuccess(searchResultProto.getStatus());

            int remainingResultCount =
                    Flags.enableClientSidePagination()
                            ? maxResults - searchResultProto.getResultsCount()
                            : searchResultProto.getQueryStats().getRequestedPageSize()
                                    - searchResultProto.getResultsCount();
            if (nextPageToken != SearchResultPage.EMPTY_PAGE_TOKEN
                    && searchResultProto.getResultsCount() > 0
                    && remainingResultCount > 0) {
                SearchResultProto.Builder finalSearchResultsBuilder =
                        SearchResultProto.newBuilder(searchResultProto);
                int initialResultBytes = searchResultProto.getResponseBytes();
                // Did not get a full page of results during the initial getNextPage. Do more
                // getNextPage calls until we get a full result page, hit maxAccumulatedResultBytes
                // limit, or run out of results.
                retrieveMoreResultsLocked(
                        searchResultProto.getNextPageToken(),
                        remainingResultCount,
                        initialResultBytes,
                        finalSearchResultsBuilder,
                        queryStatsBuilder,
                        callStatsBuilder);
                searchResultProto = finalSearchResultsBuilder.build();
            }
            if (queryStatsBuilder != null) {
                queryStatsBuilder.setStatusCode(statusProtoToResultCode(
                        searchResultProto.getStatus()));
                // Join query stats are handled by SearchResultsImpl, which has access to the
                // original SearchSpec.
                if (nextPageToken != SearchResultPage.EMPTY_PAGE_TOKEN) {
                    AppSearchLoggerHelper.copyNativeStats(searchResultProto.getQueryStats(),
                            queryStatsBuilder);
                }
            }

            if (nextPageToken != SearchResultPage.EMPTY_PAGE_TOKEN
                    && searchResultProto.getNextPageToken() == SearchResultPage.EMPTY_PAGE_TOKEN) {
                // At this point, we're guaranteed that this nextPageToken exists for this package,
                // otherwise checkNextPageToken would've thrown an exception.
                // Since the new token is 0, this is the last page. We should remove the old token
                // from our cache since it no longer refers to this query.
                synchronized (mNextPageTokensLocked) {
                    Set<Long> nextPageTokensForPackage =
                            Preconditions.checkNotNull(mNextPageTokensLocked.get(packageName));
                    nextPageTokensForPackage.remove(nextPageToken);
                }
            }

            long rewriteSearchResultLatencyStartMillis = SystemClock.elapsedRealtime();
            // Rewrite search result before we return.
            Set<String> resultSchemas = new ArraySet<>();
            SearchResultPage searchResultPage = SearchResultToProtoConverter
                    .toSearchResultPage(searchResultProto, mSchemaCacheLocked, mConfig,
                            resultSchemas);
            if (queryStatsBuilder != null) {
                queryStatsBuilder.setRewriteSearchResultLatencyMillis(
                        (int) (SystemClock.elapsedRealtime()
                                - rewriteSearchResultLatencyStartMillis))
                        .addGetVmLatencyMillis(searchResultProto.getGetVmLatencyMs())
                        .setResultSchemas(resultSchemas);
            }
            return searchResultPage;
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_NEXT_PAGE,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
            if (queryStatsBuilder != null) {
                queryStatsBuilder.setTotalLatencyMillis(
                        (int) (SystemClock.elapsedRealtime() - totalLatencyStartMillis));
            }
        }
    }

    /**
     * Invalidates the next-page token so that no more results of the related query can be returned.
     *
     * <p>This method belongs to query group.
     *
     * @param packageName   Package name of the caller.
     * @param nextPageToken The token of pre-loaded results of previously executed query to be
     *                      Invalidated.
     * @throws AppSearchException if nextPageToken is unusable.
     */
    public void invalidateNextPageToken(@NonNull String packageName, long nextPageToken,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        if (nextPageToken == SearchResultPage.EMPTY_PAGE_TOKEN) {
            // (b/208305352) Directly return here since we are no longer caching EMPTY_PAGE_TOKEN
            // in the cached token set. So no need to remove it anymore.
            return;
        }

        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastWriteOperationLatencyMillisLocked);
            }

            LogUtil.piiTrace(TAG, "invalidateNextPageToken, request", nextPageToken);
            checkNextPageToken(packageName, nextPageToken);
            mIcingSearchEngineLocked.invalidateNextPageToken(nextPageToken);

            synchronized (mNextPageTokensLocked) {
                Set<Long> tokens = mNextPageTokensLocked.get(packageName);
                if (tokens != null) {
                    tokens.remove(nextPageToken);
                } else {
                    Log.e(TAG, "Failed to invalidate token " + nextPageToken + ": tokens are not "
                            + "cached.");
                }
            }
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_INVALIDATE_NEXT_PAGE_TOKEN,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Handles expired documents.
     *
     * <p>The job will purge expired documents and propagate deletion to child documents with delete
     * propagation enabled.
     *
     * @return a {@link HandleExpiredDocumentsResultProto} object with success code
     * @throws AppSearchException if Icing failed to handle expired documents
     */
    public @NonNull HandleExpiredDocumentsResultProto handleExpiredDocuments(
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }

            HandleExpiredDocumentsResultProto resultProto =
                    mIcingSearchEngineLocked.handleExpiredDocuments();
            checkSuccess(resultProto.getStatus());

            // PersistToDisk is needed if any document was purged.
            // TODO(b/417463182): add needsPersistType field into HandleExpiredDocumentsResultProto
            //   and update the type according to it instead of checking other fields or using
            //   DEFAULT_PERSIST_TYPE.
            if (resultProto.getNumExpiredDocuments() > 0
                    || resultProto.getNumPropagatedDeletedDocuments() > 0) {
                updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            }

            return resultProto;
        } finally {
            logWriteOperationLatencyLocked(
                    totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /* totalLatencyEndMillis= */ SystemClock.elapsedRealtime(),
                    BaseStats.INTERNAL_CALL_TYPE_HANDLE_EXPIRED_DOCUMENTS_JOB,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Triggers the maintenance process for all IVF based embedding search indexes.
     *
     * @param options options for maintaining ANN index.
     * @return a {@link MaintainAnnIndexResultProto} object with success code.
     * @throws AppSearchException if Icing failed to maintain ANN index.
     */
    public @NonNull MaintainAnnIndexResultProto maintainAnnIndex(
            @NonNull MaintainAnnIndexOptions options, CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }

            MaintainAnnIndexResultProto resultProto =
                    mIcingSearchEngineLocked.maintainAnnIndex(options);
            checkSuccess(resultProto.getStatus());

            // PersistToDisk is needed if any iterations were performed, meaning the index
            // was modified.
            if (resultProto.getActualIterations() > 0) {
                // TODO(b/417463182): add needsPersistType field into MaintainAnnIndexResultProto
                //   and update the type according to it instead of checking other field(s) or
                //   using DEFAULT_PERSIST_TYPE.
                updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
            }

            return resultProto;
        } finally {
            logWriteOperationLatencyLocked(
                    totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /* totalLatencyEndMillis= */ SystemClock.elapsedRealtime(),
                    BaseStats.INTERNAL_CALL_TYPE_MAINTAIN_ANN_INDEX_JOB,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /** Reports a usage of the given document at the given timestamp. */
    public void reportUsage(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String namespace,
            @NonNull String documentId,
            long usageTimestampMillis,
            boolean systemUsage,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }

            String prefixedNamespace = createPrefix(packageName, databaseName) + namespace;
            UsageReport.UsageType usageType = systemUsage
                    ? UsageReport.UsageType.USAGE_TYPE2 : UsageReport.UsageType.USAGE_TYPE1;
            UsageReport report = UsageReport.newBuilder()
                    .setDocumentNamespace(prefixedNamespace)
                    .setDocumentUri(documentId)
                    .setUsageTimestampMs(usageTimestampMillis)
                    .setUsageType(usageType)
                    .build();

            LogUtil.piiTrace(TAG, "reportUsage, request", report.getDocumentUri(), report);
            ReportUsageResultProto result = mIcingSearchEngineLocked.reportUsage(report);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(result.getGetVmLatencyMs())
                        .addIcingSearchEngineRequestBytes(
                                result.getRequestBytes())
                        .addIcingSearchEngineResponseBytes(
                                result.getResponseBytes());
            }
            LogUtil.piiTrace(TAG, "reportUsage, response", result.getStatus(), result);
            checkSuccess(result.getStatus());

            // Report usage changes document store derived files, so persistToDisk is needed.
            // TODO(b/417463182): add needsPersistType field into ReportUsageResultProto and update
            //   the type according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_REPORT_USAGE,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Removes the given document by id.
     *
     * <p>This method belongs to mutate group.
     *
     * @param packageName        The package name that owns the document.
     * @param databaseName       The databaseName the document is in.
     * @param namespace          Namespace of the document to remove.
     * @param documentId         ID of the document to remove.
     * @param removeStatsBuilder builder for {@link RemoveStats} to hold stats for remove
     * @throws AppSearchException on IcingSearchEngine error.
     */
    public void remove(
            @NonNull String packageName,
            @NonNull String databaseName,
            @NonNull String namespace,
            @NonNull String documentId,
            RemoveStats.@Nullable Builder removeStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }

            String prefixedNamespace = createPrefix(packageName, databaseName) + namespace;
            String schemaType = null;
            if (mObserverManager.isPackageObserved(packageName)) {
                // Someone might be observing the type this document is under, but we have no way to
                // know its type without retrieving it. Do so now.
                // TODO(b/193494000): If Icing Lib can return information about the deleted
                //  document's type we can remove this code.
                if (LogUtil.isPiiTraceEnabled()) {
                    LogUtil.piiTrace(
                            TAG, "removeById, getRequest", prefixedNamespace + ", " + documentId);
                }
                GetResultProto getResult = mIcingSearchEngineLocked.get(
                        prefixedNamespace, documentId, GET_RESULT_SPEC_NO_PROPERTIES);
                if (callStatsBuilder != null) {
                    callStatsBuilder
                            .addGetVmLatencyMillis(getResult.getGetVmLatencyMs())
                            .addIcingSearchEngineRequestBytes(
                                    getResult.getRequestBytes())
                            .addIcingSearchEngineResponseBytes(
                                    getResult.getResponseBytes());
                }
                LogUtil.piiTrace(TAG, "removeById, getResponse", getResult.getStatus(), getResult);
                checkSuccess(getResult.getStatus());
                schemaType = removePrefix(getResult.getDocument().getSchema());
            }

            if (LogUtil.isPiiTraceEnabled()) {
                LogUtil.piiTrace(TAG, "removeById, request", prefixedNamespace + ", " + documentId);
            }
            DeleteResultProto deleteResultProto =
                    mIcingSearchEngineLocked.delete(prefixedNamespace, documentId);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(deleteResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineResponseBytes(
                                deleteResultProto.getResponseBytes());
            }
            LogUtil.piiTrace(
                    TAG, "removeById, response", deleteResultProto.getStatus(), deleteResultProto);

            if (removeStatsBuilder != null) {
                removeStatsBuilder.setStatusCode(statusProtoToResultCode(
                                deleteResultProto.getStatus()))
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled())
                        .addJavaLockAcquisitionLatencyMillis(
                                (int) (javaLockAcquisitionEndTimeMillis - totalLatencyStartMillis))
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
                AppSearchLoggerHelper.copyNativeStats(deleteResultProto.getDeleteStats(),
                        removeStatsBuilder);
            }
            checkSuccess(deleteResultProto.getStatus());
            // TODO(b/417463182): add needsPersistType field into DeleteResultProto and update the
            //   type according to it instead of using DEFAULT_PERSIST_TYPE.
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);

            // Update derived maps
            mDocumentLimiterLocked.reportDocumentsRemoved(packageName, /*numDocumentsDeleted=*/1);

            // Prepare notifications
            if (schemaType != null) {
                mObserverManager.onDocumentChange(
                        packageName,
                        databaseName,
                        namespace,
                        schemaType,
                        documentId,
                        mDocumentVisibilityStoreLocked,
                        mVisibilityCheckerLocked);
            }
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_REMOVE_DOCUMENT_BY_ID,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
            if (removeStatsBuilder != null) {
                removeStatsBuilder.setTotalLatencyMillis(
                        (int) (SystemClock.elapsedRealtime() - totalLatencyStartMillis));
            }
        }
    }

    /**
     * Removes documents by given query.
     *
     * <p>This method belongs to mutate group.
     *
     * <p> {@link SearchSpec} objects containing a {@link JoinSpec} are not allowed here.
     *
     * @param packageName        The package name that owns the documents.
     * @param databaseName       The databaseName the document is in.
     * @param queryExpression    Query String to search.
     * @param searchSpec         Defines what and how to remove
     * @param deletedIds collection to populate with ids of successfully deleted docs.
     * @param removeStatsBuilder builder for {@link RemoveStats} to hold stats for remove
     * @throws AppSearchException on IcingSearchEngine error.
     * @throws IllegalArgumentException if the {@link SearchSpec} contains a {@link JoinSpec}.
     */
    public void removeByQuery(@NonNull String packageName, @NonNull String databaseName,
            @NonNull String queryExpression,
            @NonNull SearchSpec searchSpec,
            @Nullable Map<String, Set<String>> deletedIds,
            RemoveStats.@Nullable Builder removeStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        if (searchSpec.getJoinSpec() != null) {
            throw new IllegalArgumentException("JoinSpec not allowed in removeByQuery, but "
                    + "JoinSpec was provided");
        }

        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            if (removeStatsBuilder != null) {
                removeStatsBuilder.addJavaLockAcquisitionLatencyMillis(
                        (int) (javaLockAcquisitionEndTimeMillis - totalLatencyStartMillis))
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }

            List<String> filterPackageNames = searchSpec.getFilterPackageNames();
            if (!filterPackageNames.isEmpty() && !filterPackageNames.contains(packageName)) {
                // We're only removing documents within the parameter `packageName`. If we're not
                // restricting our remove-query to this package name, then there's nothing for us to
                // remove.
                return;
            }

            String prefix = createPrefix(packageName, databaseName);
            if (!mNamespaceCacheLocked.getAllDocumentPrefixes().contains(prefix)) {
                // The target database is empty so we can return early and skip sending request to
                // Icing.
                return;
            }

            SearchSpecToProtoConverter searchSpecToProtoConverter =
                    new SearchSpecToProtoConverter(queryExpression, searchSpec,
                            Collections.singleton(prefix), mNamespaceCacheLocked,
                            mSchemaCacheLocked, mConfig);
            if (searchSpecToProtoConverter.hasNothingToSearch()) {
                // there is nothing to search over given their search filters, so we can return
                // early and skip sending request to Icing.
                return;
            }

            SearchSpecProto finalSearchSpec = searchSpecToProtoConverter.toSearchSpecProto(
                    mLaunchVmFeatures.isVmEnabled());

            Set<String> prefixedObservedSchemas = null;
            if (mObserverManager.isPackageObserved(packageName)) {
                prefixedObservedSchemas = new ArraySet<>();
                List<String> prefixedTargetSchemaTypes =
                        finalSearchSpec.getSchemaTypeFiltersList();
                for (int i = 0; i < prefixedTargetSchemaTypes.size(); i++) {
                    String prefixedType = prefixedTargetSchemaTypes.get(i);
                    String shortTypeName = removePrefix(prefixedType);
                    if (mObserverManager.isSchemaTypeObserved(packageName, shortTypeName)) {
                        prefixedObservedSchemas.add(prefixedType);
                    }
                }
            }

            doRemoveByQueryLocked(packageName, finalSearchSpec, prefixedObservedSchemas,
                    deletedIds, removeStatsBuilder, callStatsBuilder);

        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_REMOVE_DOCUMENTS_BY_SEARCH,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
            if (removeStatsBuilder != null) {
                removeStatsBuilder.setTotalLatencyMillis(
                                (int) (SystemClock.elapsedRealtime() - totalLatencyStartMillis))
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled());
            }

        }
    }

    /**
     * Executes removeByQuery.
     *
     * <p>Change notifications will be created if prefixedObservedSchemas is not null.
     *
     * @param packageName             The package name that owns the documents.
     * @param finalSearchSpec         The final search spec that has been written through
     *                                {@link SearchSpecToProtoConverter}.
     * @param prefixedObservedSchemas The set of prefixed schemas that have valid registered
     *                                observers. Only changes to schemas in this set will be queued.
     */
    @GuardedBy("mReadWriteLock")
    private void doRemoveByQueryLocked(
            @NonNull String packageName,
            @NonNull SearchSpecProto finalSearchSpec,
            @Nullable Set<String> prefixedObservedSchemas,
            @Nullable Map<String, Set<String>> deletedIds,
            RemoveStats.@Nullable Builder removeStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        LogUtil.piiTrace(TAG, "removeByQuery, request", finalSearchSpec);
        boolean returnDeletedDocumentInfo =
                (prefixedObservedSchemas != null && !prefixedObservedSchemas.isEmpty())
                || deletedIds != null;
        DeleteByQueryResultProto deleteResultProto =
                mIcingSearchEngineLocked.deleteByQuery(finalSearchSpec,
                        returnDeletedDocumentInfo);
        if (callStatsBuilder != null) {
            callStatsBuilder
                    .addGetVmLatencyMillis(deleteResultProto.getGetVmLatencyMs())
                    .addIcingSearchEngineRequestBytes(
                            deleteResultProto.getRequestBytes())
                    .addIcingSearchEngineResponseBytes(
                            deleteResultProto.getResponseBytes());
        }
        LogUtil.piiTrace(
                TAG, "removeByQuery, response", deleteResultProto.getStatus(), deleteResultProto);

        if (removeStatsBuilder != null) {
            removeStatsBuilder.setStatusCode(statusProtoToResultCode(
                    deleteResultProto.getStatus()));
            // TODO(b/187206766) also log query stats here once IcingLib returns it
            AppSearchLoggerHelper.copyNativeStats(deleteResultProto.getDeleteByQueryStats(),
                    removeStatsBuilder);
        }

        // It seems that the caller wants to get success if the data matching the query is
        // not in the DB because it was not there or was successfully deleted.
        checkCodeOneOf(deleteResultProto.getStatus(),
                StatusProto.Code.OK, StatusProto.Code.NOT_FOUND);
        // TODO(b/417463182): add needsPersistType field into DeleteByQueryResultProto and update
        //   the type according to it instead of using DEFAULT_PERSIST_TYPE.
        updateNeedsPersistType(DEFAULT_PERSIST_TYPE);

        // Update derived maps
        int numDocumentsDeleted =
                deleteResultProto.getDeleteByQueryStats().getNumDocumentsDeleted();
        mDocumentLimiterLocked.reportDocumentsRemoved(packageName, numDocumentsDeleted);

        if (returnDeletedDocumentInfo) {
            processDeletedDocumentInfo(
                    packageName, deleteResultProto, prefixedObservedSchemas, deletedIds);
        }
    }

    @GuardedBy("mReadWriteLock")
    private void processDeletedDocumentInfo(
            @NonNull String packageName,
            @NonNull DeleteByQueryResultProto deleteResultProto,
            @Nullable Set<String> prefixedObservedSchemas,
            @Nullable Map<String, Set<String>> deletedIds
    ) throws AppSearchException {
        for (int i = 0; i < deleteResultProto.getDeletedDocumentsCount(); ++i) {
            DeleteByQueryResultProto.DocumentGroupInfo group =
                    deleteResultProto.getDeletedDocuments(i);
            // 1. Populate deletedIds if it is provided.
            String namespace = null;
            if (deletedIds != null) {
                namespace = removePrefix(group.getNamespace());
                Set<String> deletedIdSet = deletedIds.get(namespace);
                if (deletedIdSet == null) {
                    deletedIds.put(namespace, new ArraySet<>(group.getUrisList()));
                } else {
                    deletedIdSet.addAll(group.getUrisList());
                }
            }
            // 2. If this schema type is observed, then notify the observer
            if (prefixedObservedSchemas != null
                    && prefixedObservedSchemas.contains(group.getSchema())) {
                if (namespace == null) {
                    namespace = removePrefix(group.getNamespace());
                }
                String databaseName = getDatabaseName(group.getNamespace());
                String schemaType = removePrefix(group.getSchema());
                for (int j = 0; j < group.getUrisCount(); ++j) {
                    String uri = group.getUris(j);
                    mObserverManager.onDocumentChange(
                            packageName,
                            databaseName,
                            namespace,
                            schemaType,
                            uri,
                            mDocumentVisibilityStoreLocked,
                            mVisibilityCheckerLocked);
                }
            }
        }
    }

    /** Estimates the total storage usage info data size for a specific set of packages. */
    @ExperimentalAppSearchApi
    public @NonNull StorageInfo getStorageInfoForPackages(@NonNull Set<String> packageNames,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }

            StorageInfo.Builder storageInfoBuilder = new StorageInfo.Builder();
            // read document storage info and set to storageInfoBuilder
            Set<String> wantedPrefixedDocumentNamespaces =
                    mNamespaceCacheLocked.getAllPrefixedDocumentNamespaceForPackages(packageNames);
            Set<String> wantedPrefixedBlobNamespaces =
                    mNamespaceCacheLocked.getAllPrefixedBlobNamespaceForPackages(packageNames);
            if (wantedPrefixedDocumentNamespaces.isEmpty()
                    && wantedPrefixedBlobNamespaces.isEmpty()) {
                return storageInfoBuilder.build();
            }
            StorageInfoProto storageInfoProto = getRawStorageInfoProto(callStatsBuilder);

            if (!wantedPrefixedBlobNamespaces.isEmpty()) {
                getBlobStorageInfoForNamespaces(
                        storageInfoProto, wantedPrefixedBlobNamespaces, storageInfoBuilder);
            }
            if (!wantedPrefixedDocumentNamespaces.isEmpty()) {
                getDocumentStorageInfoForNamespaces(
                        storageInfoProto, wantedPrefixedDocumentNamespaces, storageInfoBuilder);
            }
            return storageInfoBuilder.build();
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_STORAGE_INFO,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /** Estimates the storage usage info for a specific database in a package. */
    @ExperimentalAppSearchApi
    public @NonNull StorageInfo getStorageInfoForDatabase(@NonNull String packageName,
            @NonNull String databaseName,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.readLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }

            StorageInfo.Builder storageInfoBuilder = new StorageInfo.Builder();
            String prefix = createPrefix(packageName, databaseName);
            // read blob storage info and set to storageInfoBuilder
            StorageInfoProto storageInfoProto = getRawStorageInfoProto(callStatsBuilder);
            getBlobStorageInfoForPrefix(storageInfoProto, prefix, storageInfoBuilder);
            // read document storage info and set to storageInfoBuilder
            Set<String> wantedPrefixedDocumentNamespaces =
                    mNamespaceCacheLocked.getPrefixedDocumentNamespaces(prefix);
            if (wantedPrefixedDocumentNamespaces == null
                    || wantedPrefixedDocumentNamespaces.isEmpty()) {
                return storageInfoBuilder.build();
            }
            getDocumentStorageInfoForNamespaces(storageInfoProto,
                    wantedPrefixedDocumentNamespaces, storageInfoBuilder);

            return storageInfoBuilder.build();
        } finally {
            logReadOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_GET_STORAGE_INFO,
                    callStatsBuilder);
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Returns the native storage info capsuled in {@link StorageInfoResultProto} directly from
     * IcingSearchEngine.
     */
    public @NonNull StorageInfoProto getRawStorageInfoProto(
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        mReadWriteLock.readLock().lock();
        try {
            throwIfClosedLocked();
            LogUtil.piiTrace(TAG, "getStorageInfo, request");
            StorageInfoResultProto storageInfoResult = mIcingSearchEngineLocked.getStorageInfo();
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(storageInfoResult.getGetVmLatencyMs())
                        .addIcingSearchEngineResponseBytes(
                                storageInfoResult.getResponseBytes());
            }
            LogUtil.piiTrace(
                    TAG,
                    "getStorageInfo, response", storageInfoResult.getStatus(), storageInfoResult);
            checkSuccess(storageInfoResult.getStatus());
            return storageInfoResult.getStorageInfo();
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /** Get {@link GetSchemaResponse} for a given visibility database. */
    @NonNull
    public GetSchemaResponse getVisibilitySchema(@NonNull String prefix) throws AppSearchException {
        mReadWriteLock.readLock().lock();
        try {
            GetSchemaResponse.Builder responseBuilder = new GetSchemaResponse.Builder();
            Map<String, SchemaTypeConfigProto> visibilitySchemaProto =
                    mSchemaCacheLocked.getSchemaMapForPrefix(prefix);
            for (SchemaTypeConfigProto typeConfig : visibilitySchemaProto.values()) {
                SchemaTypeConfigProto.Builder typeConfigBuilder = typeConfig.toBuilder();
                removePrefixesFromSchemaType(typeConfigBuilder);
                responseBuilder.setVersion(typeConfig.getVersion());
                responseBuilder.addSchema(SchemaToProtoConverter.toAppSearchSchema(
                        typeConfigBuilder));
            }
            return responseBuilder.build();
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Extracts and returns {@link StorageInfo} from {@link StorageInfoProto} based on
     * prefixed namespaces.
     *
     * @param storageInfoProto   The source {@link StorageInfoProto} containing storage information
     *                           to be analyzed.
     * @param prefixedNamespaces A set of prefixed namespaces that the storage information will be
     *                           filtered against. Only namespaces in this set will be included
     *                           in the analysis.
     * @param storageInfoBuilder The {@link StorageInfo.Builder} used to and build the resulting
     *                           {@link StorageInfo}. This builder will be modified with calculated
     *                           values.
     */
    private static void getDocumentStorageInfoForNamespaces(
            @NonNull StorageInfoProto storageInfoProto,
            @NonNull Set<String> prefixedNamespaces,
            StorageInfo.@NonNull Builder storageInfoBuilder) {
        if (!storageInfoProto.hasDocumentStorageInfo()) {
            return;
        }

        long totalStorageSize = storageInfoProto.getTotalStorageSize();
        DocumentStorageInfoProto documentStorageInfo =
                storageInfoProto.getDocumentStorageInfo();
        int totalDocuments =
                documentStorageInfo.getNumAliveDocuments()
                        + documentStorageInfo.getNumExpiredDocuments();

        if (totalStorageSize == 0 || totalDocuments == 0) {
            // Maybe we can exit early and also avoid a divide by 0 error.
            return;
        }

        // Accumulate stats across the package's namespaces.
        int aliveDocuments = 0;
        int expiredDocuments = 0;
        int aliveNamespaces = 0;
        List<NamespaceStorageInfoProto> namespaceStorageInfos =
                documentStorageInfo.getNamespaceStorageInfoList();
        for (int i = 0; i < namespaceStorageInfos.size(); i++) {
            NamespaceStorageInfoProto namespaceStorageInfo = namespaceStorageInfos.get(i);
            // The namespace from icing lib is already the prefixed format
            if (prefixedNamespaces.contains(namespaceStorageInfo.getNamespace())) {
                if (namespaceStorageInfo.getNumAliveDocuments() > 0) {
                    aliveNamespaces++;
                    aliveDocuments += namespaceStorageInfo.getNumAliveDocuments();
                }
                expiredDocuments += namespaceStorageInfo.getNumExpiredDocuments();
            }
        }
        int namespaceDocuments = aliveDocuments + expiredDocuments;

        // Since we don't have the exact size of all the documents, we do an estimation. Note
        // that while the total storage takes into account schema, index, etc. in addition to
        // documents, we'll only calculate the percentage based on number of documents a
        // client has.
        storageInfoBuilder
                .setSizeBytes((long) (namespaceDocuments * 1.0 / totalDocuments * totalStorageSize))
                .setAliveDocumentsCount(aliveDocuments)
                .setAliveNamespacesCount(aliveNamespaces);
    }

    /**
     * Extracts and returns blob storage information from {@link StorageInfoProto} based on
     * a namespace prefix.
     *
     * @param storageInfoProto   The source {@link StorageInfoProto} containing blob storage
     *                           information to be analyzed.
     * @param prefix             The prefix to match namespaces against. Only blob storage for
     *                           namespaces starting with this prefix will be included.
     * @param storageInfoBuilder The {@link StorageInfo.Builder} used to and build the resulting
     *                           {@link StorageInfo}. This builder will be modified with calculated
     *                           values.
     */
    @ExperimentalAppSearchApi
    private void getBlobStorageInfoForPrefix(
            @NonNull StorageInfoProto storageInfoProto,
            @NonNull String prefix,
            StorageInfo.@NonNull Builder storageInfoBuilder) {
        Set<String> prefixedNamespaces = new ArraySet<>();
        List<NamespaceBlobStorageInfoProto> blobStorageInfoProtos =
                storageInfoProto.getNamespaceBlobStorageInfoList();
        for (int i = 0; i < blobStorageInfoProtos.size(); i++) {
            String prefixedNamespace = blobStorageInfoProtos.get(i).getNamespace();
            if (prefixedNamespace.startsWith(prefix)) {
                prefixedNamespaces.add(prefixedNamespace);
            }
        }
        getBlobStorageInfoForNamespaces(storageInfoProto, prefixedNamespaces, storageInfoBuilder);
    }

    /**
     * Extracts and returns blob storage information from {@link StorageInfoProto} based on prefixed
     * namespaces.
     *
     * @param storageInfoProto   The source {@link StorageInfoProto} containing blob storage
     *                           information to be analyzed.
     * @param prefixedNamespaces A set of prefixed namespaces that the blob storage information will
     *                           be filtered against. Only namespaces in this set will be
     *                           included in the analysis.
     * @param storageInfoBuilder The {@link StorageInfo.Builder} used to and build the resulting
     *                           {@link StorageInfo}. This builder will be modified with
     *                           calculated values.
     */
    @ExperimentalAppSearchApi
    private void getBlobStorageInfoForNamespaces(
            @NonNull StorageInfoProto storageInfoProto,
            @NonNull Set<String> prefixedNamespaces,
            StorageInfo.@NonNull Builder storageInfoBuilder) {
        if (storageInfoProto.getNamespaceBlobStorageInfoCount() == 0) {
            return;
        }
        List<NamespaceBlobStorageInfoProto> blobStorageInfoProtos =
                storageInfoProto.getNamespaceBlobStorageInfoList();
        long blobSizeBytes = 0;
        int blobCount = 0;
        for (int i = 0; i < blobStorageInfoProtos.size(); i++) {
            NamespaceBlobStorageInfoProto blobStorageInfoProto = blobStorageInfoProtos.get(i);
            if (prefixedNamespaces.contains(blobStorageInfoProto.getNamespace())) {
                if (Flags.enableAppSearchManageBlobFiles()) {
                    List<String> blobFileNames = blobStorageInfoProto.getBlobFileNamesList();
                    for (int j = 0; j < blobFileNames.size(); j++) {
                        String blobFileName = blobFileNames.get(j);
                        try {
                            File blobFile = getSafeBlobFileLocked(blobFileName);
                            blobSizeBytes += blobFile.length();
                        } catch (AppSearchException | IOException e) {
                            Log.e(
                                    TAG,
                                    "Path traversal/resolution error for blob storage info file"
                                            + " name: "
                                            + blobFileName,
                                    e);
                        }
                    }
                    blobCount += blobFileNames.size();
                } else {
                    blobSizeBytes += blobStorageInfoProto.getBlobSize();
                    blobCount += blobStorageInfoProto.getNumBlobs();
                }
            }
        }
        storageInfoBuilder.setBlobsCount(blobCount).setBlobsSizeBytes(blobSizeBytes);
    }

    /**
     * Returns the native debug info capsuled in {@link DebugInfoResultProto} directly from
     * IcingSearchEngine.
     *
     * @param verbosity The verbosity of the debug info. {@link DebugInfoVerbosity.Code#BASIC}
     *                  will return the simplest debug information.
     *                  {@link DebugInfoVerbosity.Code#DETAILED} will return more detailed
     *                  debug information as indicated in the comments in debug.proto
     */
    public @NonNull DebugInfoProto getRawDebugInfoProto(DebugInfoVerbosity.@NonNull Code verbosity)
            throws AppSearchException {
        mReadWriteLock.readLock().lock();
        try {
            throwIfClosedLocked();
            LogUtil.piiTrace(TAG, "getDebugInfo, request");
            DebugInfoResultProto debugInfoResult = mIcingSearchEngineLocked.getDebugInfo(
                    verbosity);
            LogUtil.piiTrace(TAG, "getDebugInfo, response", debugInfoResult.getStatus(),
                    debugInfoResult);
            checkSuccess(debugInfoResult.getStatus());
            return debugInfoResult.getDebugInfo();
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Persists all update/delete requests to the disk.
     *
     * <p>If the app crashes after a call to PersistToDisk with {@link PersistType.Code#FULL}, Icing
     * would be able to fully recover all data written up to this point without a costly recovery
     * process.
     *
     * <p>If the app crashes after a call to PersistToDisk with {@link PersistType.Code#LITE}, Icing
     * would trigger a costly recovery process in next initialization. After that, Icing would still
     * be able to recover all written data - excepting Usage data. Usage data is only guaranteed
     * to be safe after a call to PersistToDisk with {@link PersistType.Code#FULL}
     *
     * <p>If the app crashes after an update/delete request has been made, but before any call to
     * PersistToDisk, then all data in Icing will be lost.
     *
     * @param persistType the amount of data to persist. {@link PersistType.Code#LITE} will only
     *                    persist the minimal amount of data to ensure all data can be recovered.
     *                    {@link PersistType.Code#FULL} will persist all data necessary to
     *                    prevent data loss without needing data recovery.
     * @throws AppSearchException on any error that AppSearch persist data to disk.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void persistToDisk(@Nullable String callingPackageName,
            @BaseStats.CallType int triggerCallType,
            PersistType.@NonNull Code persistType,
            @Nullable AppSearchLogger logger,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        PersistToDiskStats.Builder statsBuilder = null;
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (callStatsBuilder != null) {
                callStatsBuilder.setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked);
            }
            if (logger != null) {
                statsBuilder = new PersistToDiskStats.Builder(callingPackageName, triggerCallType)
                        .addJavaLockAcquisitionLatencyMillis(
                                (int) (javaLockAcquisitionEndTimeMillis
                                        - totalLatencyStartMillis))
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked)
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled());
            }

            LogUtil.piiTrace(TAG, "persistToDisk, request", persistType);
            PersistToDiskResultProto persistToDiskResultProto =
                    mIcingSearchEngineLocked.persistToDisk(persistType);
            if (mAccountStoreLocked != null) {
                mAccountStoreLocked.persistToDisk();
            }
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(persistToDiskResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineResponseBytes(
                                persistToDiskResultProto.getResponseBytes());
            }
            LogUtil.piiTrace(
                    TAG,
                    "persistToDisk, response",
                    persistToDiskResultProto.getStatus(),
                    persistToDiskResultProto);
            if (statsBuilder != null) {
                AppSearchLoggerHelper.copyNativeStats(persistToDiskResultProto.getPersistStats(),
                        statsBuilder);
                statsBuilder.setStatusCode(statusProtoToResultCode(
                        persistToDiskResultProto.getStatus()))
                        .setTotalLatencyMillis(
                                (int) (SystemClock.elapsedRealtime() - totalLatencyStartMillis));
            }
            checkSuccess(persistToDiskResultProto.getStatus());
            mNeedsPersistType.updateAndGet(currNeedsPersistType -> {
                int currNeedsPersistLevel = getPersistTypeLevel(currNeedsPersistType);
                int completedPersistLevel = getPersistTypeLevel(persistType);
                // Reset mNeedsPersistType ONLY IF persistToDisk was completed with persistType
                // level no lower than the current mNeedsPersistType's level.
                return completedPersistLevel >= currNeedsPersistLevel ? PersistType.Code.UNKNOWN
                        : currNeedsPersistType;
            });
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_FLUSH,
                    callStatsBuilder);
            mReadWriteLock.writeLock().unlock();
            if (logger != null) {
                logger.logStats(statsBuilder.build());
            }
        }
    }

    /**
     * Remove all {@link AppSearchSchema}s and {@link GenericDocument}s under the given package.
     *
     * @param packageName The name of package to be removed.
     * @throws AppSearchException if we cannot remove the data.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void clearPackageData(@NonNull String packageName) throws AppSearchException,
            IOException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            if (LogUtil.DEBUG) {
                Log.d(TAG, "Clear data for package: " + packageName);
            }
            // TODO(b/193494000): We are calling getPackageToDatabases here and in several other
            //  places within AppSearchImpl. This method is not efficient and does a lot of string
            //  manipulation. We should find a way to cache the package to database map so it can
            //  just be obtained from a local variable instead of being parsed out of the prefixed
            //  map.
            Set<String> existingPackages = getPackageToDatabases().keySet();
            if (existingPackages.contains(packageName)) {
                existingPackages.remove(packageName);
                prunePackageData(existingPackages);
            }
            if (mRevocableFileDescriptorStore != null) {
                mRevocableFileDescriptorStore.revokeForPackage(packageName);
            }
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.INTERNAL_CALL_TYPE_PRUNE_PACKAGE_DATA,
                    /*callStatsBuilder=*/ null);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Remove all {@link AppSearchSchema}s and {@link GenericDocument}s that doesn't belong to any
     * of the given installed packages
     *
     * @param installedPackages The name of all installed package.
     * @throws AppSearchException if we cannot remove the data.
     */
    public void prunePackageData(@NonNull Set<String> installedPackages) throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            throwIfClosedLocked();
            Map<String, Set<String>> packageToDatabases = getPackageToDatabases();
            if (installedPackages.containsAll(packageToDatabases.keySet())) {
                // No package got removed. We are good.
                return;
            }

            // Prune schema proto and delete documents
            boolean successfullyDeletedData = false;
            Set<String> databasesToDelete = new ArraySet<>();
            Set<String> allSchemaPrefixes = mSchemaCacheLocked.getAllPrefixes();
            for (String prefix : allSchemaPrefixes) {
                String packageName = getPackageName(prefix);
                if (!installedPackages.contains(packageName)) {
                    databasesToDelete.add(prefix);
                }
            }

            if (databasesToDelete.size()
                    < PRUNE_PACKAGE_USING_FULL_SET_SCHEMA_THRESHOLD) {
                // Use database-scoped set schema request to prune the schemas and documents
                // a single database at a time.
                for (String database : databasesToDelete) {
                    // Apply an empty schema and set force override to true to remove all
                    // schemas and documents that don't belong to any of the installed packages.
                    SetSchemaRequestProto emptySetSchemaRequestProto =
                            SetSchemaRequestProto.newBuilder()
                                    .setSchema(SchemaProto.newBuilder().build())
                                    .setDatabase(database)
                                    .setIgnoreErrorsAndDeleteDocuments(true)
                                    .build();
                    LogUtil.piiTrace(
                            TAG,
                            "clearPackageData.setSchema for database, request",
                            emptySetSchemaRequestProto);
                    SetSchemaResultProto setSchemaResultProto =
                            mIcingSearchEngineLocked.setSchemaWithRequestProto(
                                    emptySetSchemaRequestProto);
                    LogUtil.piiTrace(
                            TAG,
                            "clearPackageData.setSchema, response",
                            setSchemaResultProto.getStatus(),
                            setSchemaResultProto);

                    // Determine whether it succeeded.
                    checkSuccess(setSchemaResultProto.getStatus());
                    if (Flags.enableUseNeedsPersistTypeFromIcing()) {
                        updateNeedsPersistType(setSchemaResultProto.getNeedsPersistType());
                    } else {
                        updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
                    }
                }
                successfullyDeletedData = true;
            }

            if (!successfullyDeletedData) {
                prunePackageDataUsingFullSetSchemaLocked(installedPackages);
            }

            // Prune cached maps once schema and documents have been successfully deleted
            for (Map.Entry<String, Set<String>> entry : packageToDatabases.entrySet()) {
                String packageName = entry.getKey();
                Set<String> databaseNames = entry.getValue();
                if (!installedPackages.contains(packageName) && databaseNames != null) {
                    mDocumentLimiterLocked.reportPackageRemoved(packageName);
                    synchronized (mNextPageTokensLocked) {
                        mNextPageTokensLocked.remove(packageName);
                    }
                    for (String databaseName : databaseNames) {
                        String removedPrefix = createPrefix(packageName, databaseName);
                        Set<String> removedSchemas = mSchemaCacheLocked.removePrefix(removedPrefix);
                        if (mDocumentVisibilityStoreLocked != null) {
                            mDocumentVisibilityStoreLocked.removeVisibility(
                                    removedSchemas, /*callStatsBuilder=*/null);
                        }

                        mNamespaceCacheLocked.removeDocumentNamespaces(removedPrefix);
                    }
                }
            }
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.INTERNAL_CALL_TYPE_PRUNE_PACKAGE_DATA,
                    /*callStatsBuilder=*/ null);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Remove all {@link AppSearchSchema}s and {@link GenericDocument}s that doesn't belong to any
     * of the given installed packages by resetting the full schema for the remaining installed
     * packages.
     *
     * @param installedPackages The name of all installed package.
     * @throws AppSearchException if we cannot remove the data.
     */
    private void prunePackageDataUsingFullSetSchemaLocked(@NonNull Set<String> installedPackages)
            throws AppSearchException {
        SchemaProto existingSchema = getSchemaProtoLocked(/*callStatsBuilder=*/null);
        SchemaProto.Builder newSchemaBuilder = SchemaProto.newBuilder();
        for (int i = 0; i < existingSchema.getTypesCount(); i++) {
            String packageName = getPackageName(existingSchema.getTypes(i).getSchemaType());
            if (installedPackages.contains(packageName)) {
                newSchemaBuilder.addTypes(existingSchema.getTypes(i));
            }
        }

        SchemaProto finalSchema = newSchemaBuilder.build();

        // Apply schema, set force override to true to remove all schemas and documents that
        // doesn't belong to any of these installed packages.
        LogUtil.piiTrace(
                TAG,
                "clearPackageData.setSchema, request",
                finalSchema.getTypesCount(),
                finalSchema);
        SetSchemaResultProto setSchemaResultProto = mIcingSearchEngineLocked.setSchema(
                finalSchema, /*ignoreErrorsAndDeleteDocuments=*/ true);
        LogUtil.piiTrace(
                TAG,
                "clearPackageData.setSchema, response",
                setSchemaResultProto.getStatus(),
                setSchemaResultProto);

        // Determine whether it succeeded.
        checkSuccess(setSchemaResultProto.getStatus());
        if (Flags.enableUseNeedsPersistTypeFromIcing()) {
            updateNeedsPersistType(setSchemaResultProto.getNeedsPersistType());
        } else {
            updateNeedsPersistType(DEFAULT_PERSIST_TYPE);
        }
    }

    /**
     * Deletes all blob files managed by AppSearch.
     *
     * @throws AppSearchException if an I/O error occurs.
     */
    @GuardedBy("mReadWriteLock")
    private void deleteBlobFilesLocked() throws AppSearchException {
        if (!Flags.enableAppSearchManageBlobFiles()) {
            return;
        }
        if (mBlobFilesDir.isFile() && !mBlobFilesDir.delete()) {
            throw new AppSearchException(AppSearchResult.RESULT_IO_ERROR,
                    "The blob file directory is a file and cannot delete it.");
        }
        if (!mBlobFilesDir.exists() && !mBlobFilesDir.mkdirs()) {
            throw new AppSearchException(AppSearchResult.RESULT_IO_ERROR,
                    "The blob file directory does not exist and cannot create a new one.");
        }
        File[] blobFiles = mBlobFilesDir.listFiles();
        if (blobFiles == null) {
            throw new AppSearchException(AppSearchResult.RESULT_IO_ERROR,
                    "Cannot list the blob files.");
        }
        for (int i = 0; i < blobFiles.length; i++) {
            File blobFile = blobFiles[i];
            if (!blobFile.delete()) {
                Log.e(TAG, "Cannot delete the blob file: " + blobFile.getName());
            }
        }
    }

    /**
     * Clears documents and schema across all packages and databaseNames.
     *
     * <p>This method belongs to mutate group.
     *
     * @throws AppSearchException on IcingSearchEngine error.
     */
    @GuardedBy("mReadWriteLock")
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    private void resetLocked(InitializeStats.@Nullable Builder initStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        LogUtil.piiTrace(TAG, "icingSearchEngine.reset, request");
        ResetResultProto resetResultProto = mIcingSearchEngineLocked.reset();
        if (callStatsBuilder != null) {
            callStatsBuilder
                    .addGetVmLatencyMillis(resetResultProto.getGetVmLatencyMs())
                    .addIcingSearchEngineResponseBytes(
                            resetResultProto.getResponseBytes());
        }
        LogUtil.piiTrace(
                TAG,
                "icingSearchEngine.reset, response",
                resetResultProto.getStatus(),
                resetResultProto);
        mOptimizeIntervalCount.set(0);
        mSchemaCacheLocked.clear();
        mNamespaceCacheLocked.clear();

        // We just reset the index. So there is no need to retrieve the actual storage info. We know
        // that there are no actual namespaces.
        List<NamespaceStorageInfoProto> emptyNamespaceInfos = Collections.emptyList();
        mDocumentLimiterLocked =
                new DocumentLimiter(
                        mConfig.getDocumentCountLimitStartThreshold(),
                        mConfig.getPerPackageDocumentCountLimit(), emptyNamespaceInfos);
        synchronized (mNextPageTokensLocked) {
            mNextPageTokensLocked.clear();
        }
        if (initStatsBuilder != null) {
            initStatsBuilder
                    .setHasReset(true)
                    .setResetStatusCode(statusProtoToResultCode(resetResultProto.getStatus()));
            Log.i(TAG, "IcingSearchEngine Reset returned with status: "
                    + resetResultProto.getStatus());
        }

        checkSuccess(resetResultProto.getStatus());
        // TODO(b/417463182): add needsPersistType field into ResetResultProto and update the type
        //   according to it instead of using DEFAULT_PERSIST_TYPE.
        updateNeedsPersistType(DEFAULT_PERSIST_TYPE);

        // Delete all blob files if AppSearch manages them.
        deleteBlobFilesLocked();
        if (mAccountStoreLocked != null) {
            mAccountStoreLocked.reset();
        }
    }

    /** Wrapper around schema changes */
    @VisibleForTesting
    static class RewrittenSchemaResults {
        // Any prefixed types that used to exist in the schema, but are deleted in the new one.
        // This set will be empty if rewrittenSchema is called with database-scoped schema
        // operations enabled.
        final Set<String> mDeletedPrefixedTypes = new ArraySet<>();

        // Map of prefixed schema types to SchemaTypeConfigProtos that were part of the new schema.
        final Map<String, SchemaTypeConfigProto> mRewrittenPrefixedTypes = new ArrayMap<>();
    }

    /**
     * Rewrites all types in the given {@code schema}. The rewrite prepends {@code prefix} to the
     * schema types, and also populates the schema's database field accordingly.
     *
     * @param prefix           The full prefix to prepend to the schema.
     * @param newSchema        Schema with types to rewrite.
     * @param populateDatabase Whether to populate the database field in the rewritten schema
     * @return a map containing the rewritten schema type names and their corresponding rewritten
     * protos.
     */
    static Map<String, SchemaTypeConfigProto> getRewrittenPrefixedTypes(@NonNull String prefix,
            @NonNull SchemaProto newSchema) {
        Map<String, SchemaTypeConfigProto> newTypesToProto = new ArrayMap<>();
        // Rewrite the schema type to include the typePrefix.
        for (int typeIdx = 0; typeIdx < newSchema.getTypesCount(); typeIdx++) {
            SchemaTypeConfigProto.Builder typeConfigBuilder =
                    newSchema.getTypes(typeIdx).toBuilder();

            // Rewrite SchemaProto.types.schema_type and populate SchemaProto.types.database
            String newSchemaType = prefix + typeConfigBuilder.getSchemaType();
            typeConfigBuilder.setSchemaType(newSchemaType);
            typeConfigBuilder.setDatabase(prefix);

            // Rewrite SchemaProto.types.properties.schema_type
            for (int propertyIdx = 0;
                    propertyIdx < typeConfigBuilder.getPropertiesCount();
                    propertyIdx++) {
                PropertyConfigProto.Builder propertyConfigBuilder =
                        typeConfigBuilder.getProperties(propertyIdx).toBuilder();
                if (!propertyConfigBuilder.getSchemaType().isEmpty()) {
                    String newPropertySchemaType =
                            prefix + propertyConfigBuilder.getSchemaType();
                    propertyConfigBuilder.setSchemaType(newPropertySchemaType);
                    typeConfigBuilder.setProperties(propertyIdx, propertyConfigBuilder);
                }
            }

            // Rewrite SchemaProto.types.parent_types
            for (int parentTypeIdx = 0; parentTypeIdx < typeConfigBuilder.getParentTypesCount();
                    parentTypeIdx++) {
                String newParentType = prefix + typeConfigBuilder.getParentTypes(parentTypeIdx);
                typeConfigBuilder.setParentTypes(parentTypeIdx, newParentType);
            }

            newTypesToProto.put(newSchemaType, typeConfigBuilder.build());
        }
        return newTypesToProto;
    }

    /**
     * Rewrite the {@link InternalVisibilityConfig} to add given prefix in the schemaType of the
     * given List of {@link InternalVisibilityConfig}
     *
     * @param prefix                   The full prefix to prepend to the visibilityConfigs.
     * @param visibilityConfigs        The visibility configs that need to add prefix
     * @param removedVisibilityConfigs The removed configs that is not included in the given
     *                                 visibilityConfigs.
     * @return The List of {@link InternalVisibilityConfig} that contains prefixed in its schema
     * types.
     */
    private List<InternalVisibilityConfig> rewriteVisibilityConfigs(@NonNull String prefix,
            @NonNull List<InternalVisibilityConfig> visibilityConfigs,
            @NonNull Set<String> removedVisibilityConfigs) {
        List<InternalVisibilityConfig> prefixedVisibilityConfigs =
                new ArrayList<>(visibilityConfigs.size());
        for (int i = 0; i < visibilityConfigs.size(); i++) {
            InternalVisibilityConfig visibilityConfig = visibilityConfigs.get(i);
            // The VisibilityConfig is controlled by the client and it's untrusted but we
            // make it safe by appending a prefix.
            // We must control the package-database prefix. Therefore even if the client
            // fake the id, they can only mess their own app. That's totally allowed and
            // they can do this via the public API too.
            // TODO(b/275592563): Move prefixing into VisibilityConfig
            //  .createVisibilityDocument and createVisibilityOverlay
            String namespace = visibilityConfig.getSchemaType();
            String prefixedNamespace = prefix + namespace;
            prefixedVisibilityConfigs.add(
                    new InternalVisibilityConfig.Builder(visibilityConfig)
                            .setSchemaType(prefixedNamespace)
                            .build());
            // This schema has visibility settings. We should keep it from the removal list.
            removedVisibilityConfigs.remove(prefixedNamespace);
        }
        return prefixedVisibilityConfigs;
    }

    /**
     * Retrieves the full SchemaProto stored in IcingLib. The returned SchemaProto contains types
     * across all prefixes.
     */
    @VisibleForTesting
    @GuardedBy("mReadWriteLock")
    SchemaProto getSchemaProtoLocked(
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        LogUtil.piiTrace(TAG, "getSchema, request");
        GetSchemaResultProto schemaProto = mIcingSearchEngineLocked.getSchema();
        LogUtil.piiTrace(TAG, "getSchema, response", schemaProto.getStatus(), schemaProto);
        if (callStatsBuilder != null) {
            callStatsBuilder
                    .addGetVmLatencyMillis(schemaProto.getGetVmLatencyMs())
                    .addIcingSearchEngineResponseBytes(
                            schemaProto.getResponseBytes());
        }
        // TODO(b/161935693) check GetSchemaResultProto is success or not. Call reset() if it's not.
        // TODO(b/161935693) only allow GetSchemaResultProto NOT_FOUND on first run
        checkCodeOneOf(schemaProto.getStatus(), StatusProto.Code.OK, StatusProto.Code.NOT_FOUND);
        return schemaProto.getSchema();
    }

    /**
     * Retrieves the SchemaProto from IcingLib for the specified prefix. The returned SchemaProto
     * will only contain types for the matching the schema database prefix.
     *
     * <p> {@link #getSchemaProtoLocked(CallStats.Builder)} should be used instead when the
     * entire schema is needed.
     *
     * @param prefix  The full prefix for which to retrieve the schema.
     */
    @VisibleForTesting
    @GuardedBy("mReadWriteLock")
    SchemaProto getSchemaProtoForPrefixLocked(@NonNull String prefix) throws AppSearchException {
        LogUtil.piiTrace(TAG, "getSchemaForDatabase, request", prefix);
        GetSchemaResultProto schemaProto = mIcingSearchEngineLocked.getSchemaForDatabase(prefix);
        LogUtil.piiTrace(TAG, "getSchemaForDatabase, response", schemaProto.getStatus(),
                schemaProto);
        checkCodeOneOf(schemaProto.getStatus(), StatusProto.Code.OK, StatusProto.Code.NOT_FOUND);
        return schemaProto.getSchema();
    }

    private void addNextPageToken(String packageName, long nextPageToken) {
        if (nextPageToken == SearchResultPage.EMPTY_PAGE_TOKEN) {
            // There is no more pages. No need to add it.
            return;
        }
        synchronized (mNextPageTokensLocked) {
            Set<Long> tokens = mNextPageTokensLocked.get(packageName);
            if (tokens == null) {
                tokens = new ArraySet<>();
                mNextPageTokensLocked.put(packageName, tokens);
            }
            tokens.add(nextPageToken);
        }
    }

    private void checkNextPageToken(String packageName, long nextPageToken)
            throws AppSearchException {
        if (nextPageToken == SearchResultPage.EMPTY_PAGE_TOKEN) {
            // Swallow the check for empty page token, token = 0 means there is no more page and it
            // won't return anything from Icing.
            return;
        }
        synchronized (mNextPageTokensLocked) {
            Set<Long> nextPageTokens = mNextPageTokensLocked.get(packageName);
            if (nextPageTokens == null || !nextPageTokens.contains(nextPageToken)) {
                throw new AppSearchException(RESULT_SECURITY_ERROR,
                        "Package \"" + packageName + "\" cannot use nextPageToken: "
                                + nextPageToken);
            }
        }
    }

    /**
     * Adds an {@link ObserverCallback} to monitor changes within the databases owned by
     * {@code targetPackageName} if they match the given
     * {@link androidx.appsearch.observer.ObserverSpec}.
     *
     * <p>If the data owned by {@code targetPackageName} is not visible to you, the registration
     * call will succeed but no notifications will be dispatched. Notifications could start flowing
     * later if {@code targetPackageName} changes its schema visibility settings.
     *
     * <p>If no package matching {@code targetPackageName} exists on the system, the registration
     * call will succeed but no notifications will be dispatched. Notifications could start flowing
     * later if {@code targetPackageName} is installed and starts indexing data.
     *
     * <p>Note that this method does not take the standard read/write lock that guards I/O, so it
     * will not queue behind I/O. Therefore it is safe to call from any thread including UI or
     * binder threads.
     *
     * @param listeningPackageAccess Visibility information about the app that wants to receive
     *                               notifications.
     * @param targetPackageName      The package that owns the data the observer wants to be
     *                               notified for.
     * @param spec                   Describes the kind of data changes the observer should trigger
     *                               for.
     * @param executor               The executor on which to trigger the observer callback to
     *                               deliver notifications.
     * @param observer               The callback to trigger on notifications.
     */
    public void registerObserverCallback(
            @NonNull CallerAccess listeningPackageAccess,
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull Executor executor,
            @NonNull ObserverCallback observer) {
        // This method doesn't consult mSchemaMap or mNamespaceMap, and it will register
        // observers for types that don't exist. This is intentional because we notify for types
        // being created or removed. If we only registered observer for existing types, it would
        // be impossible to ever dispatch a notification of a type being added.
        mObserverManager.registerObserverCallback(
                listeningPackageAccess, targetPackageName, spec, executor, observer);
    }

    /**
     * Removes an {@link ObserverCallback} from watching the databases owned by
     * {@code targetPackageName}.
     *
     * <p>All observers which compare equal to the given observer via
     * {@link ObserverCallback#equals} are removed. This may be 0, 1, or many observers.
     *
     * <p>Note that this method does not take the standard read/write lock that guards I/O, so it
     * will not queue behind I/O. Therefore it is safe to call from any thread including UI or
     * binder threads.
     */
    public void unregisterObserverCallback(
            @NonNull String targetPackageName, @NonNull ObserverCallback observer) {
        mObserverManager.unregisterObserverCallback(targetPackageName, observer);
    }

    /**
     * Retrieves the documents owned by {@code targetPackageName} that were added, updated or
     * removed after the point in time described by {@code paginationToken}.
     *
     * <p>Only changes to documents whose schema types match the given {@link ObserverSpec} and
     * are visible to the caller, as described by {@code callerAccess}, are returned. To enforce
     * this, the request sent to Icing is restricted to the prefixed schema types of
     * {@code targetPackageName} that the caller can access. Since both schema types and
     * namespaces are prefixed with the package and database name in Icing, this ensures that
     * Icing only returns changes for the target package. The results returned by Icing are
     * additionally filtered against the same set of schema types as a defensive measure.
     *
     * <p>Changes to documents whose schema types no longer exist (e.g. documents that were
     * removed as a result of their schema type being removed) are not returned, since visibility
     * can no longer be checked for those schema types.
     *
     * <p>This method belongs to query group.
     *
     * @param targetPackageName The package whose document changes to retrieve.
     * @param spec              Describes which schema types to retrieve changes for. If
     *                          {@link ObserverSpec#getFilterSchemas} is empty, changes to all
     *                          schema types visible to the caller are retrieved.
     * @param paginationToken   Describes from which point in time to retrieve changes.
     * @param callerAccess      Visibility access info of the calling app.
     * @throws AppSearchException on IcingSearchEngine error.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    @RequiresFlag(Flags.FLAG_ENABLE_OFFLINE_OBSERVERS)
    public @NonNull DocumentChangeResponse getDocumentChanges(
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull OfflineObserverPaginationToken paginationToken,
            @NonNull CallerAccess callerAccess) throws AppSearchException {
        Preconditions.checkNotNull(targetPackageName);
        Preconditions.checkNotNull(spec);
        Preconditions.checkNotNull(paginationToken);
        Preconditions.checkNotNull(callerAccess);

        mReadWriteLock.readLock().lock();
        try {
            throwIfClosedLocked();

            // Collect the prefixed schema types owned by the target package that match the spec
            // and that the caller has access to.
            Set<String> allowedPrefixedSchemaTypes = getVisiblePrefixedSchemaTypesForObserverLocked(
                    targetPackageName, spec, callerAccess);
            if (allowedPrefixedSchemaTypes.isEmpty()) {
                // Icing treats an empty schema filter as "all schema types", so we must not call
                // into Icing here. There is nothing the caller can see, so return an empty
                // response that preserves the caller's position.
                return new DocumentChangeResponse(
                        Collections.emptyList(), /*hasMoreChanges=*/ false, paginationToken,
                        new CompletenessRecord(CompletenessRecord.COMPLETENESS_RECORD_COMPLETE,
                                /*deletionCutoffTimestampMillis=*/ 0));
            }

            GetDocumentChangesRequestProto request = GetDocumentChangesRequestProto.newBuilder()
                    .addAllSchemaFilters(allowedPrefixedSchemaTypes)
                    .setPageToken(DocumentChangeResponseProto.PaginationToken.newBuilder()
                            .setLastSyncTimestampMs(paginationToken.getLastSyncTimestampMillis()))
                    .build();
            DocumentChangeResponseProto responseProto =
                    mIcingSearchEngineLocked.getDocumentChanges(request);
            LogUtil.piiTrace(TAG, "getDocumentChanges, response", responseProto.getStatus(),
                    responseProto);
            checkSuccess(responseProto.getStatus());

            return toDocumentChangeResponse(responseProto, allowedPrefixedSchemaTypes,
                    paginationToken);
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Returns the prefixed schema types owned by {@code targetPackageName} that match the given
     * {@link ObserverSpec} and that are visible to the caller.
     */
    @GuardedBy("mReadWriteLock")
    @RequiresFlag(Flags.FLAG_ENABLE_OFFLINE_OBSERVERS)
    private @NonNull Set<String> getVisiblePrefixedSchemaTypesForObserverLocked(
            @NonNull String targetPackageName,
            @NonNull ObserverSpec spec,
            @NonNull CallerAccess callerAccess) {
        Set<String> filterSchemas = spec.getFilterSchemas();
        Set<String> allowedPrefixedSchemaTypes = new ArraySet<>();
        for (String prefix : mSchemaCacheLocked.getAllPrefixes()) {
            if (!getPackageName(prefix).equals(targetPackageName)) {
                continue;
            }
            for (String prefixedSchemaType
                    : mSchemaCacheLocked.getSchemaMapForPrefix(prefix).keySet()) {
                if (!filterSchemas.isEmpty()
                        && !filterSchemas.contains(
                                prefixedSchemaType.substring(prefix.length()))) {
                    continue;
                }
                if (!VisibilityUtil.isSchemaSearchableByCaller(
                        callerAccess,
                        targetPackageName,
                        prefixedSchemaType,
                        mDocumentVisibilityStoreLocked,
                        mVisibilityCheckerLocked)) {
                    continue;
                }
                allowedPrefixedSchemaTypes.add(prefixedSchemaType);
            }
        }
        return allowedPrefixedSchemaTypes;
    }

    /**
     * Converts a {@link DocumentChangeResponseProto} into a {@link DocumentChangeResponse},
     * removing prefixes and dropping any change sets whose schema type is not in
     * {@code allowedPrefixedSchemaTypes}.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    @RequiresFlag(Flags.FLAG_ENABLE_OFFLINE_OBSERVERS)
    private static @NonNull DocumentChangeResponse toDocumentChangeResponse(
            @NonNull DocumentChangeResponseProto responseProto,
            @NonNull Set<String> allowedPrefixedSchemaTypes,
            @NonNull OfflineObserverPaginationToken requestPaginationToken)
            throws AppSearchException {
        List<DocumentChangeRecord> documentChangeRecords =
                new ArrayList<>(responseProto.getDocumentChangeSetsCount());
        for (int i = 0; i < responseProto.getDocumentChangeSetsCount(); i++) {
            DocumentChangeResponseProto.DocumentChangeSetProto changeSetProto =
                    responseProto.getDocumentChangeSets(i);
            String prefixedSchemaType = changeSetProto.getSchema();
            String prefixedNamespace = changeSetProto.getNameSpace();
            if (!allowedPrefixedSchemaTypes.contains(prefixedSchemaType)) {
                // Defensive check: Icing should only return changes for the requested schema
                // types.
                continue;
            }
            String prefix = getPrefix(prefixedSchemaType);
            if (!prefix.equals(getPrefix(prefixedNamespace))) {
                // Defensive check: the namespace must belong to the same package and database as
                // the schema type.
                continue;
            }
            // Icing returns the change tokens in chronological order of their operation
            // timestamps, so preserve that order.
            int changeTokensCount = changeSetProto.getChangeTokensCount();
            Map<String, Long> operationTimestampsMillisByDocumentId =
                    new LinkedHashMap<>(changeTokensCount);
            // Construct the mapping of document IDs to operation timestamps in the order of the
            // change tokens.
            for (int j = 0; j < changeTokensCount; j++) {
                DocumentChangeResponseProto.DocumentChangeSetProto.ChangeToken tokenProto =
                        changeSetProto.getChangeTokens(j);
                // Icing should return each document at most once, but defensively keep only its
                // latest change.
                operationTimestampsMillisByDocumentId.remove(tokenProto.getUri());
                operationTimestampsMillisByDocumentId.put(
                        tokenProto.getUri(), tokenProto.getOperationTimestampMs());
            }
            if (operationTimestampsMillisByDocumentId.isEmpty()) {
                continue;
            }
            documentChangeRecords.add(new DocumentChangeRecord(
                    new DocumentChangeInfo(
                            getPackageName(prefix),
                            getDatabaseName(prefix),
                            prefixedNamespace.substring(prefix.length()),
                            prefixedSchemaType.substring(prefix.length()),
                            operationTimestampsMillisByDocumentId.keySet()),
                    operationTimestampsMillisByDocumentId));
        }

        OfflineObserverPaginationToken nextPaginationToken =
                responseProto.hasNextPageToken()
                        ? new OfflineObserverPaginationToken(
                                responseProto.getNextPageToken().getLastSyncTimestampMs())
                        : requestPaginationToken;
        // Icing always sets the deletion cutoff, and sets it to
        // NO_MISSING_DELETIONS_CUTOFF_TIMESTAMP_MILLIS if no deletions are missing. Any other
        // value, including the default of an unset field, is treated as incomplete so that a
        // missing cutoff can't be mistaken for a complete response.
        long deletionCutoffTimestampMillis = responseProto.getDeletionCutoffTimestampMs();
        CompletenessRecord completenessRecord =
                deletionCutoffTimestampMillis == NO_MISSING_DELETIONS_CUTOFF_TIMESTAMP_MILLIS
                        ? new CompletenessRecord(CompletenessRecord.COMPLETENESS_RECORD_COMPLETE,
                                /*deletionCutoffTimestampMillis=*/ 0)
                        : new CompletenessRecord(
                                CompletenessRecord.COMPLETENESS_RECORD_DELETIONS_INCOMPLETE,
                                deletionCutoffTimestampMillis);
        return new DocumentChangeResponse(
                documentChangeRecords, responseProto.getHasMoreChanges(), nextPaginationToken,
                completenessRecord);
    }

    /**
     * Dispatches the pending change notifications one at a time.
     *
     * <p>The notifications are dispatched on the respective executors that were provided at the
     * time of observer registration. This method does not take the standard read/write lock that
     * guards I/O, so it is safe to call from any thread including UI or binder threads.
     *
     * <p>Exceptions thrown from notification dispatch are logged but otherwise suppressed.
     */
    public void dispatchAndClearChangeNotifications() {
        mObserverManager.dispatchAndClearPendingNotifications();
    }

    /**
     * Checks the given status code and throws an {@link AppSearchException} if code is an error.
     *
     * @throws AppSearchException on error codes.
     */
    private static void checkSuccess(StatusProto statusProto) throws AppSearchException {
        checkCodeOneOf(statusProto, StatusProto.Code.OK);
    }

    /**
     * Checks the given status code is one of the provided codes, and throws an
     * {@link AppSearchException} if it is not.
     */
    private static void checkCodeOneOf(StatusProto statusProto, StatusProto.Code... codes)
            throws AppSearchException {
        if (!isCodeOneOf(statusProto, codes)) {
            throw new AppSearchException(
                    ResultCodeToProtoConverter.toResultCode(statusProto.getCode()),
                    statusProto.getMessage());
        }
    }

    /**
     * Returns true if the status is OK or WARNING_DATA_LOSS, false otherwise.
     */
    private static boolean isSuccess(StatusProto statusProto) {
        return isCodeOneOf(statusProto, StatusProto.Code.OK);
    }

    /**
     * Returns true if the status is one of codes or WARNING_DATA_LOSS, false otherwise.
     */
    private static boolean isCodeOneOf(StatusProto statusProto, StatusProto.Code... codes) {
        for (int i = 0; i < codes.length; i++) {
            if (codes[i] == statusProto.getCode()) {
                return true;
            }
        }
        if (statusProto.getCode() == StatusProto.Code.WARNING_DATA_LOSS) {
            // TODO: May want to propagate WARNING_DATA_LOSS up to AppSearchSession so they can
            //  choose to log the error or potentially pass it on to clients.
            Log.w(TAG, "Encountered WARNING_DATA_LOSS: " + statusProto.getMessage());
            return true;
        }
        return false;
    }

    /**
     * Checks whether {@link IcingSearchEngine#optimize()} should be called to release resources.
     *
     * <p>This method should be only called after a mutation to local storage backend which
     * deletes a mass of data and could release lots resources after
     * {@link IcingSearchEngine#optimize()}.
     *
     * <p>This method will trigger {@link IcingSearchEngine#getOptimizeInfo()} to check
     * resources that could be released for every {@link #CHECK_OPTIMIZE_INTERVAL} mutations.
     *
     * <p>{@link IcingSearchEngine#optimize()} should be called only if
     * {@link GetOptimizeInfoResultProto} shows there is enough resources could be released.
     *
     * @param mutationSize The number of how many mutations have been executed for current request.
     *                     An inside counter will accumulates it. Once the counter reaches
     *                     {@link #CHECK_OPTIMIZE_INTERVAL},
     *                     {@link IcingSearchEngine#getOptimizeInfo()} will be triggered and the
     *                     counter will be reset.
     */
    public void checkForOptimize(int mutationSize,
            OptimizeStats.@Nullable Builder optimizeStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        if (mOptimizeIntervalCount.addAndGet(mutationSize) >= CHECK_OPTIMIZE_INTERVAL) {
            checkForOptimize(optimizeStatsBuilder, callStatsBuilder);
        }
    }

    /**
     * Checks whether {@link IcingSearchEngine#optimize()} should be called to release resources.
     *
     * <p>This method will directly trigger {@link IcingSearchEngine#getOptimizeInfo()} to check
     * resources that could be released.
     *
     * <p>{@link IcingSearchEngine#optimize()} should be called only if
     * {@link OptimizeStrategy#shouldOptimize(GetOptimizeInfoResultProto)} return true.
     */
    public void checkForOptimize(OptimizeStats.@Nullable Builder optimizeStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        // With the upgradable lock, use the upgrade lock so that reads are not blocked while
        // checking and preparing the optimize, and it is only upgraded to the write lock for
        // swapping in the optimized storage.
        Lock lock = mConfig.enableUpgradableLockAndTwoStageOptimize()
                ? mReadWriteLock.upgradeLock() : mReadWriteLock.writeLock();
        boolean twoStageOptimizeStarted = false;
        lock.lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (optimizeStatsBuilder != null) {
                int lockAcquisitionLatencyMillis =
                        (int) (javaLockAcquisitionEndTimeMillis - totalLatencyStartMillis);
                optimizeStatsBuilder.addJavaLockAcquisitionLatencyMillis(
                        lockAcquisitionLatencyMillis);
                if (mConfig.enableUpgradableLockAndTwoStageOptimize()) {
                    // The 2-stage optimize adds the time to upgrade the lock later.
                    optimizeStatsBuilder.setJavaReadLockAcquisitionLatencyMillis(
                            lockAcquisitionLatencyMillis);
                }
            }
            GetOptimizeInfoResultProto optimizeInfo = getOptimizeInfoResultLocked(callStatsBuilder);
            checkSuccess(optimizeInfo.getStatus());
            mOptimizeIntervalCount.set(0);
            if (mOptimizeStrategy.shouldOptimize(optimizeInfo)) {
                if (mConfig.enableUpgradableLockAndTwoStageOptimize()) {
                    // The upgrade lock is not reentrant, so call the locked version directly.
                    twoStageOptimizeStarted = true;
                    twoStageOptimizeUpgradeLocked(
                            javaLockAcquisitionEndTimeMillis, optimizeStatsBuilder,
                            callStatsBuilder);
                } else {
                    // optimize() re-enters the write lock.
                    optimize(optimizeStatsBuilder, callStatsBuilder);
                }
            }
        } finally {
            if (!mConfig.enableUpgradableLockAndTwoStageOptimize()) {
                logWriteOperationLatencyLocked(totalLatencyStartMillis,
                        javaLockAcquisitionEndTimeMillis,
                        /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                        BaseStats.CALL_TYPE_OPTIMIZE,
                        /*callStatsBuilder=*/ null);
            } else if (!twoStageOptimizeStarted) {
                // The lock was never upgraded, so this was a read operation.
                logReadOperationLatencyLocked(totalLatencyStartMillis,
                        javaLockAcquisitionEndTimeMillis,
                        /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                        BaseStats.CALL_TYPE_OPTIMIZE,
                        /*callStatsBuilder=*/ null);
            }
            // Otherwise, twoStageOptimizeUpgradeLocked already logged Stage 1 as a read operation
            // and Stage 2 as a write operation.
            lock.unlock();
        }
        // TODO(b/147699081): Return OptimizeResultProto & log lost data detail once we add
        //  a field to indicate lost_schema and lost_documents in OptimizeResultProto.
        //  go/icing-library-apis.
    }

    /** Triggers {@link IcingSearchEngine#optimize()} directly. */
    public void optimize(OptimizeStats.@Nullable Builder optimizeStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder) throws AppSearchException {
        if (mConfig.enableUpgradableLockAndTwoStageOptimize()) {
            long totalLatencyStartMillis = SystemClock.elapsedRealtime();
            UpgradeableReadWriteLock.UpgradeLock upgradeLock = mReadWriteLock.upgradeLock();
            upgradeLock.lock();
            try {
                long upgradeLockAcquiredMillis = SystemClock.elapsedRealtime();
                if (optimizeStatsBuilder != null) {
                    int readLockAcquisitionLatencyMillis =
                            (int) (upgradeLockAcquiredMillis - totalLatencyStartMillis);
                    optimizeStatsBuilder
                            .setJavaReadLockAcquisitionLatencyMillis(
                                    readLockAcquisitionLatencyMillis)
                            .addJavaLockAcquisitionLatencyMillis(readLockAcquisitionLatencyMillis);
                }
                twoStageOptimizeUpgradeLocked(
                        upgradeLockAcquiredMillis, optimizeStatsBuilder, callStatsBuilder);
            } finally {
                upgradeLock.unlock();
            }
            return;
        }
        long totalLatencyStartMillis = SystemClock.elapsedRealtime();
        long javaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.writeLock().lock();
        try {
            javaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            int javaLockAcquisitionLatencyMillis =
                    (int) (javaLockAcquisitionEndTimeMillis - totalLatencyStartMillis);
            LogUtil.piiTrace(TAG, "optimize, request");
            OptimizeResultProto optimizeResultProto = mIcingSearchEngineLocked.optimize();
            // Optimize flushes data internally, so persistToDisk is not needed for the caller.
            LogUtil.piiTrace(
                    TAG,
                    "optimize, response", optimizeResultProto.getStatus(), optimizeResultProto);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(optimizeResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineResponseBytes(
                                optimizeResultProto.getResponseBytes());
            }
            if (optimizeStatsBuilder != null) {
                optimizeStatsBuilder.setStatusCode(
                        statusProtoToResultCode(optimizeResultProto.getStatus()))
                        .addJavaLockAcquisitionLatencyMillis(javaLockAcquisitionLatencyMillis)
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked)
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled())
                        .addGetVmLatencyMillis(optimizeResultProto.getGetVmLatencyMs());
                AppSearchLoggerHelper.copyNativeStats(optimizeResultProto.getOptimizeStats(),
                        optimizeStatsBuilder);
            }
            checkSuccess(optimizeResultProto.getStatus());

            removeOptimizedBlobFilesLocked(optimizeResultProto.getBlobFileNamesToRemoveList());
        } finally {
            logWriteOperationLatencyLocked(totalLatencyStartMillis,
                    javaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_OPTIMIZE,
                    /*callStatsBuilder=*/ null);
            mReadWriteLock.writeLock().unlock();
        }
    }

    /**
     * Runs the 2-stage Icing optimize. The caller must hold the upgrade lock (not upgraded). This
     * method upgrades it to the write lock for Stage 2, and does not release it.
     *
     * <ol>
     *     <li>Stage 1, under the upgrade lock in read mode: {@link
     *     IcingSearchEngineInterface#optimizePrepareDestDirectory()} compacts the storage into a
     *     temporary directory, while reads can still run concurrently. Like the single-stage
     *     Icing optimize, it is preceded by a {@link PersistType.Code#FULL} persist unless
     *     {@link Flags#enableOptimizeImprovements()} is enabled.
     *     <li>Stage 2, after upgrading to the write lock: {@link
     *     IcingSearchEngineInterface#optimizeSwapToDestDirectory} swaps the prepared directory in.
     * </ol>
     *
     * <p>Upgrading the lock lets no other writer in between the two stages, so Icing does not
     * abort Stage 2 because of writes from AppSearch.
     *
     * <p>Reads are only blocked by Stage 2, but writes are blocked for as long as the upgrade lock
     * is held. So the last write operation latency only counts Stage 2, while the last read or
     * write operation latency counts the whole time since the upgrade lock was acquired.
     *
     * @param upgradeLockAcquiredMillis the time when the caller acquired the upgrade lock.
     */
    @GuardedBy("mReadWriteLock")
    private void twoStageOptimizeUpgradeLocked(
            long upgradeLockAcquiredMillis,
            OptimizeStats.@Nullable Builder optimizeStatsBuilder,
            CallStats.@Nullable Builder callStatsBuilder)
            throws AppSearchException {
        OptimizePrepareResultProto optimizePrepareResultProto;

        // Stage 1: prepare the optimized storage under the upgrade lock in read mode.
        try {
            throwIfClosedLocked();
            if (optimizeStatsBuilder != null) {
                optimizeStatsBuilder
                        .setLastBlockingOperation(mLastReadOrWriteOperationLocked)
                        .setLastBlockingOperationLatencyMillis(
                                mLastReadOrWriteOperationLatencyMillisLocked)
                        .setLaunchVmEnabled(mLaunchVmFeatures.isVmEnabled())
                        .setLaunchAiSealEnabled(mLaunchVmFeatures.isAiSealEnabled());
            }

            // Holding the read lock guarantees no AppSearch write between persist and prepare.
            if (!Flags.enableOptimizeImprovements()) {
                LogUtil.piiTrace(TAG, "optimize persistToDisk, request");
                PersistToDiskResultProto persistToDiskResultProto =
                        mIcingSearchEngineLocked.persistToDisk(PersistType.Code.FULL);
                LogUtil.piiTrace(
                        TAG,
                        "optimize persistToDisk, response",
                        persistToDiskResultProto.getStatus(),
                        persistToDiskResultProto);
                if (callStatsBuilder != null) {
                    callStatsBuilder
                            .addGetVmLatencyMillis(persistToDiskResultProto.getGetVmLatencyMs())
                            .addIcingSearchEngineResponseBytes(
                                    persistToDiskResultProto.getResponseBytes());
                }
                if (optimizeStatsBuilder != null) {
                    optimizeStatsBuilder
                            .setStatusCode(
                                    statusProtoToResultCode(persistToDiskResultProto.getStatus()))
                            .addGetVmLatencyMillis(persistToDiskResultProto.getGetVmLatencyMs());
                }
                checkSuccess(persistToDiskResultProto.getStatus());
            }

            LogUtil.piiTrace(TAG, "optimizePrepareDestDirectory, request");
            optimizePrepareResultProto = mIcingSearchEngineLocked.optimizePrepareDestDirectory();
            LogUtil.piiTrace(
                    TAG,
                    "optimizePrepareDestDirectory, response",
                    optimizePrepareResultProto.getStatus(),
                    optimizePrepareResultProto);
            // TODO(b/448657720): Record the VM latency and response bytes of
            //  optimizePrepareDestDirectory in callStatsBuilder and optimizeStatsBuilder (which
            //  also counts it as an Icing call), once OptimizePrepareResultProto has the
            //  get_vm_latency_ms and response_bytes fields.
            if (optimizeStatsBuilder != null) {
                optimizeStatsBuilder.setStatusCode(
                        statusProtoToResultCode(optimizePrepareResultProto.getStatus()));
                // Stage 1 carries the actual optimize stats (document counts, storage sizes...).
                AppSearchLoggerHelper.copyNativeStats(
                        optimizePrepareResultProto.getOptimizeStats(), optimizeStatsBuilder);
            }
            checkSuccess(optimizePrepareResultProto.getStatus());
        } finally {
            // Writes have been blocked since the upgrade lock was acquired. If Stage 2 runs, it
            // overwrites this.
            logReadOperationLatencyLocked(upgradeLockAcquiredMillis,
                    /*javaLockAcquisitionEndTimeMillis=*/ upgradeLockAcquiredMillis,
                    /*totalLatencyEndMillis=*/ SystemClock.elapsedRealtime(),
                    BaseStats.CALL_TYPE_OPTIMIZE,
                    /*callStatsBuilder=*/ null);
        }

        // Stage 2: upgrade to the write lock and swap the prepared storage in. No other writer can
        // get in between the two stages.
        long swapLatencyStartMillis = SystemClock.elapsedRealtime();
        long swapJavaLockAcquisitionEndTimeMillis = 0;
        mReadWriteLock.upgradeLock().upgrade();
        try {
            swapJavaLockAcquisitionEndTimeMillis = SystemClock.elapsedRealtime();
            if (optimizeStatsBuilder != null) {
                int lockUpgradeLatencyMillis =
                        (int) (swapJavaLockAcquisitionEndTimeMillis - swapLatencyStartMillis);
                optimizeStatsBuilder
                        .setJavaLockUpgradeLatencyMillis(lockUpgradeLatencyMillis)
                        .addJavaLockAcquisitionLatencyMillis(lockUpgradeLatencyMillis);
            }
            LogUtil.piiTrace(TAG, "optimizeSwapToDestDirectory, request");
            OptimizeResultProto optimizeResultProto =
                    mIcingSearchEngineLocked.optimizeSwapToDestDirectory(
                            optimizePrepareResultProto);
            LogUtil.piiTrace(
                    TAG,
                    "optimizeSwapToDestDirectory, response",
                    optimizeResultProto.getStatus(),
                    optimizeResultProto);
            if (callStatsBuilder != null) {
                callStatsBuilder
                        .addGetVmLatencyMillis(optimizeResultProto.getGetVmLatencyMs())
                        .addIcingSearchEngineResponseBytes(
                                optimizeResultProto.getResponseBytes());
            }
            if (optimizeStatsBuilder != null) {
                optimizeStatsBuilder
                        .setStatusCode(statusProtoToResultCode(optimizeResultProto.getStatus()))
                        .setNativeLatencyMillis(
                                optimizePrepareResultProto.getOptimizeStats().getLatencyMs()
                                        + optimizeResultProto.getOptimizeStats().getLatencyMs())
                        .addGetVmLatencyMillis(optimizeResultProto.getGetVmLatencyMs());
            }
            checkSuccess(optimizeResultProto.getStatus());

            removeOptimizedBlobFilesLocked(optimizeResultProto.getBlobFileNamesToRemoveList());
        } finally {
            long swapLatencyEndMillis = SystemClock.elapsedRealtime();
            // Reads were only blocked by Stage 2.
            logWriteOperationLatencyLocked(swapLatencyStartMillis,
                    swapJavaLockAcquisitionEndTimeMillis,
                    /*totalLatencyEndMillis=*/ swapLatencyEndMillis,
                    BaseStats.CALL_TYPE_OPTIMIZE,
                    /*callStatsBuilder=*/ null);
            // Writes were blocked by both stages.
            mLastReadOrWriteOperationLatencyMillisLocked =
                    (int) (swapLatencyEndMillis - upgradeLockAcquiredMillis);
        }
    }

    /**
     * Removes the blob files that are no longer referenced after optimize, if AppSearch manages
     * blob files.
     */
    @GuardedBy("mReadWriteLock")
    private void removeOptimizedBlobFilesLocked(@NonNull List<String> blobFileNamesToRemove) {
        if (!Flags.enableAppSearchManageBlobFiles()) {
            return;
        }
        for (int i = 0; i < blobFileNamesToRemove.size(); i++) {
            String blobFileNameToRemove = blobFileNamesToRemove.get(i);
            try {
                File blobFileToRemove = getSafeBlobFileLocked(blobFileNameToRemove);
                if (!blobFileToRemove.delete()) {
                    Log.e(
                            TAG,
                            "Cannot delete the optimized blob file: "
                                    + blobFileToRemove.getName());
                }
            } catch (AppSearchException | IOException e) {
                Log.e(
                        TAG,
                        "Path traversal/resolution error for optimized blob file to"
                                + " remove: "
                                + blobFileNameToRemove,
                        e);
            }
        }
    }

    /**
     * Sync the current Android logging level to Icing for the entire process. No lock required.
     */
    public static void syncLoggingLevelToIcing() {
        String icingTag = IcingSearchEngine.getLoggingTag();
        if (icingTag == null) {
            Log.e(TAG, "Received null logging tag from Icing");
            return;
        }
        if (LogUtil.DEBUG) {
            if (Log.isLoggable(icingTag, Log.VERBOSE)) {
                boolean unused = IcingSearchEngine.setLoggingLevel(LogSeverity.Code.VERBOSE,
                        /*verbosity=*/ (short) 1);
                return;
            } else if (Log.isLoggable(icingTag, Log.DEBUG)) {
                boolean unused = IcingSearchEngine.setLoggingLevel(LogSeverity.Code.DBG);
                return;
            }
        }
        if (LogUtil.INFO) {
            if (Log.isLoggable(icingTag, Log.INFO)) {
                boolean unused = IcingSearchEngine.setLoggingLevel(LogSeverity.Code.INFO);
                return;
            }
        }
        if (Log.isLoggable(icingTag, Log.WARN)) {
            boolean unused = IcingSearchEngine.setLoggingLevel(LogSeverity.Code.WARNING);
        } else if (Log.isLoggable(icingTag, Log.ERROR)) {
            boolean unused = IcingSearchEngine.setLoggingLevel(LogSeverity.Code.ERROR);
        } else {
            boolean unused = IcingSearchEngine.setLoggingLevel(LogSeverity.Code.FATAL);
        }
    }

    @GuardedBy("mReadWriteLock")
    @VisibleForTesting
    GetOptimizeInfoResultProto getOptimizeInfoResultLocked(
            CallStats.@Nullable Builder callStatsBuilder) {
        LogUtil.piiTrace(TAG, "getOptimizeInfo, request");
        GetOptimizeInfoResultProto result = mIcingSearchEngineLocked.getOptimizeInfo();
        LogUtil.piiTrace(TAG, "getOptimizeInfo, response", result.getStatus(), result);
        if (callStatsBuilder != null) {
            callStatsBuilder.addGetVmLatencyMillis(result.getGetVmLatencyMs());
        }
        return result;
    }

    /**
     * Returns all prefixed schema types saved in AppSearch.
     *
     * <p>This method is inefficient to call repeatedly.
     */
    public @NonNull List<String> getAllPrefixedSchemaTypes() {
        mReadWriteLock.readLock().lock();
        try {
            return mSchemaCacheLocked.getAllPrefixedSchemaTypes();
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Converts an erroneous status code from the Icing status enums to the AppSearchResult enums.
     *
     * <p>Callers should ensure that the status code is not OK or WARNING_DATA_LOSS.
     *
     * @param statusProto StatusProto with error code to translate into an
     *                    {@link AppSearchResult} code.
     * @return {@link AppSearchResult} error code
     */
    @AppSearchResult.ResultCode private static int statusProtoToResultCode(
            @NonNull StatusProto statusProto) {
        return ResultCodeToProtoConverter.toResultCode(statusProto.getCode());
    }

    private static void verifyCallingBlobHandle(@NonNull String callingPackageName,
            @NonNull String callingDatabaseName, @NonNull AppSearchBlobHandle blobHandle)
            throws AppSearchException {
        if (!blobHandle.getPackageName().equals(callingPackageName)) {
            throw new AppSearchException(AppSearchResult.RESULT_INVALID_ARGUMENT,
                    "Blob package doesn't match calling package, calling package: "
                            + callingPackageName + ", blob package: "
                            + blobHandle.getPackageName());
        }
        if (!blobHandle.getDatabaseName().equals(callingDatabaseName)) {
            throw new AppSearchException(AppSearchResult.RESULT_INVALID_ARGUMENT,
                    "Blob database doesn't match calling database, calling database: "
                            + callingDatabaseName + ", blob database: "
                            + blobHandle.getDatabaseName());
        }
    }

    /**
     * Returns whether the database is in a stable state after initialization. If not, then we may
     * need flushing.
     */
    private boolean hasDatabaseStateChangedAfterInit(
            @NonNull InitializeResultProto initializeResultProto) {
        // TODO(b/417463182): add boolean field(s) into InitializeResultProto indicating whether
        //   ground truths and derived files have changed or not, and we can have a simpler way here
        //   to decide if persistToDisk is needed or not.
        InitializeStatsProto initializeStatsProto = initializeResultProto.getInitializeStats();
        return initializeStatsProto.getDocumentStoreDataStatus()
                        != InitializeStatsProto.DocumentStoreDataStatus.NO_DATA_LOSS
                || initializeStatsProto.getSchemaStoreRecoveryCause()
                        != InitializeStatsProto.RecoveryCause.NONE
                || initializeStatsProto.getDocumentStoreRecoveryCause()
                        != InitializeStatsProto.RecoveryCause.NONE
                || initializeStatsProto.getIndexRestorationCause()
                        != InitializeStatsProto.RecoveryCause.NONE
                || initializeStatsProto.getIntegerIndexRestorationCause()
                        != InitializeStatsProto.RecoveryCause.NONE
                || initializeStatsProto.getQualifiedIdJoinIndexRestorationCause()
                        != InitializeStatsProto.RecoveryCause.NONE
                || initializeStatsProto.getEmbeddingIndexRestorationCause()
                        != InitializeStatsProto.RecoveryCause.NONE;
    }

    /** Calls getSchema in a thread safe manner. */
    public @NonNull SchemaProto rawGetSchema() {
        mReadWriteLock.readLock().lock();
        try {
            return mIcingSearchEngineLocked.getSchema().getSchema();
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /** Calls search in a thread safe manner. */
    public @NonNull SearchResultProto rawSearch(
            @NonNull SearchSpecProto spec, @NonNull ScoringSpecProto scoringSpec,
            @NonNull ResultSpecProto resultSpec) {
        mReadWriteLock.readLock().lock();
        try {
            return mIcingSearchEngineLocked.search(spec, scoringSpec, resultSpec);
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /** Calls getSchema in a thread safe manner. */
    public @NonNull SearchResultProto rawGetNextPage(long nextPageToken) {
        mReadWriteLock.readLock().lock();
        try {
            return mIcingSearchEngineLocked.getNextPage(nextPageToken);
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /**
     * Calls getAllBlobInfos in a thread safe manner.
     *
     * <p>Currently this is only used and tested in PlatformStorage.
     */
    public @NonNull BlobProto rawGetAllBlobInfos() {
        mReadWriteLock.readLock().lock();
        try {
            return mIcingSearchEngineLocked.getAllBlobInfos();
        } finally {
            mReadWriteLock.readLock().unlock();
        }
    }

    /** Gets the flush guarantee level of the given type. Larger level means stronger guarantee. */
    private static int getPersistTypeLevel(PersistType.@NonNull Code persistType) {
        switch (persistType) {
            case LITE:
                return 1;
            case RECOVERY_PROOF:
                // fall through
            case SHUTDOWN:
                return 2;
            case FULL:
                // fall through
            case DESTRUCTOR:
                return 3;
            case UNKNOWN:
                // fall through
            default:
                return 0;
        }
    }

    /**
     * Logs the operation latency of a write operation. This method is guarded by
     * {@code mReadWriteLock}.
     */
    @GuardedBy("mReadWriteLock")
    private void logWriteOperationLatencyLocked(long totalLatencyStartMillis,
            long javaLockAcquisitionEndTimeMillis,
            long totalLatencyEndMillis,
            @BaseStats.CallType int callType,
            CallStats.@Nullable Builder callStatsBuilder) {
        int executeTime = (int) (totalLatencyEndMillis - javaLockAcquisitionEndTimeMillis);
        mLastWriteOperationLocked = callType;
        mLastWriteOperationLatencyMillisLocked = executeTime;
        // The write operation will also block read operation, calling logReadOperationLatencyLocked
        logReadOperationLatencyLocked(totalLatencyStartMillis,
                javaLockAcquisitionEndTimeMillis,
                totalLatencyEndMillis,
                callType,
                callStatsBuilder);
    }

    /**
     * Logs the operation latency of a read operation. This method is guarded by
     * {@code mReadWriteLock}.
     */
    @GuardedBy("mReadWriteLock")
    private void logReadOperationLatencyLocked(long totalLatencyStartMillis,
            long javaLockAcquisitionEndTimeMillis,
            long totalLatencyEndMillis,
            @BaseStats.CallType int callType,
            CallStats.@Nullable Builder callStatsBuilder) {
        int executeTime = (int) (totalLatencyEndMillis - javaLockAcquisitionEndTimeMillis);
        if (callStatsBuilder != null) {
            // This is a read operation, only write operation could be a blocker.
            callStatsBuilder.addJavaLockAcquisitionLatencyMillis(
                            (int) (javaLockAcquisitionEndTimeMillis - totalLatencyStartMillis))
                    .setUnblockedAppSearchLatencyMillis(executeTime);
        }
        mLastReadOrWriteOperationLocked = callType;
        mLastReadOrWriteOperationLatencyMillisLocked = executeTime;
    }
}
