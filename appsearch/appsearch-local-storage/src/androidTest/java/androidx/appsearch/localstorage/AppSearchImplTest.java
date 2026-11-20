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

import static androidx.appsearch.app.AppSearchResult.RESULT_INVALID_ARGUMENT;
import static androidx.appsearch.app.AppSearchResult.RESULT_NOT_FOUND;
import static androidx.appsearch.app.AppSearchResult.RESULT_OUT_OF_SPACE;
import static androidx.appsearch.localstorage.util.PrefixUtil.addPrefixToDocument;
import static androidx.appsearch.localstorage.util.PrefixUtil.createPrefix;
import static androidx.appsearch.localstorage.util.PrefixUtil.getPrefix;
import static androidx.appsearch.localstorage.visibilitystore.VisibilityStore.BLOB_ANDROID_V_OVERLAY_DATABASE_NAME;
import static androidx.appsearch.localstorage.visibilitystore.VisibilityStore.BLOB_VISIBILITY_DATABASE_NAME;
import static androidx.appsearch.localstorage.visibilitystore.VisibilityStore.DOCUMENT_ANDROID_V_OVERLAY_DATABASE_NAME;
import static androidx.appsearch.localstorage.visibilitystore.VisibilityStore.DOCUMENT_VISIBILITY_DATABASE_NAME;
import static androidx.appsearch.localstorage.visibilitystore.VisibilityStore.VISIBILITY_PACKAGE_NAME;
import static androidx.appsearch.testutil.AppSearchTestUtils.calculateDigest;
import static androidx.appsearch.testutil.AppSearchTestUtils.createMockVisibilityChecker;
import static androidx.appsearch.testutil.AppSearchTestUtils.generateRandomBytes;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.when;

import android.accounts.Account;
import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import androidx.annotation.OptIn;
import androidx.appsearch.app.AppSearchAccount;
import androidx.appsearch.app.AppSearchBatchResult;
import androidx.appsearch.app.AppSearchBlobHandle;
import androidx.appsearch.app.AppSearchResult;
import androidx.appsearch.app.AppSearchSchema;
import androidx.appsearch.app.EmbeddingVector;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.GenericDocument;
import androidx.appsearch.app.GetByDocumentIdRequest;
import androidx.appsearch.app.GetSchemaResponse;
import androidx.appsearch.app.InternalPutDocumentResponse;
import androidx.appsearch.app.InternalSetSchemaResponse;
import androidx.appsearch.app.InternalVisibilityConfig;
import androidx.appsearch.app.JoinSpec;
import androidx.appsearch.app.PackageIdentifier;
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
import androidx.appsearch.localstorage.stats.InitializeStats;
import androidx.appsearch.localstorage.stats.OptimizeStats;
import androidx.appsearch.localstorage.stats.PersistToDiskStats;
import androidx.appsearch.localstorage.stats.PutDocumentStats;
import androidx.appsearch.localstorage.stats.QueryStats;
import androidx.appsearch.localstorage.stats.RemoveStats;
import androidx.appsearch.localstorage.stats.SetSchemaStats;
import androidx.appsearch.localstorage.util.PrefixUtil;
import androidx.appsearch.localstorage.visibilitystore.CallerAccess;
import androidx.appsearch.localstorage.visibilitystore.VisibilityChecker;
import androidx.appsearch.localstorage.visibilitystore.VisibilityStore;
import androidx.appsearch.localstorage.visibilitystore.VisibilityToDocumentConverter;
import androidx.appsearch.localstorage.visibilitystore.VisibilityUtil;
import androidx.appsearch.observer.DocumentChangeInfo;
import androidx.appsearch.observer.ObserverSpec;
import androidx.appsearch.observer.SchemaChangeInfo;
import androidx.appsearch.stats.BaseStats;
import androidx.appsearch.testutil.AppSearchEmail;
import androidx.appsearch.testutil.AppSearchTestUtils;
import androidx.appsearch.testutil.TestObserverCallback;
import androidx.appsearch.testutil.flags.RequiresFlagsDisabled;
import androidx.appsearch.testutil.flags.RequiresFlagsEnabled;
import androidx.collection.ArrayMap;
import androidx.collection.ArraySet;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.FlakyTest;

import com.google.android.appsearch.proto.AndroidVOverlayProto;
import com.google.android.appsearch.proto.PackageIdentifierProto;
import com.google.android.appsearch.proto.VisibilityConfigProto;
import com.google.android.icing.IcingSearchEngine;
import com.google.android.icing.IcingSearchEngineInterface;
import com.google.android.icing.proto.BlobProto;
import com.google.android.icing.proto.DebugInfoProto;
import com.google.android.icing.proto.DebugInfoVerbosity;
import com.google.android.icing.proto.DocumentGroupInfoProto;
import com.google.android.icing.proto.DocumentProto;
import com.google.android.icing.proto.GetSchemaResultProto;
import com.google.android.icing.proto.HandleExpiredDocumentsResultProto;
import com.google.android.icing.proto.IcingSearchEngineOptions;
import com.google.android.icing.proto.InitializeResultProto;
import com.google.android.icing.proto.MaintainAnnIndexOptions;
import com.google.android.icing.proto.MaintainAnnIndexResultProto;
import com.google.android.icing.proto.PersistToDiskResultProto;
import com.google.android.icing.proto.PersistType;
import com.google.android.icing.proto.PropertyProto;
import com.google.android.icing.proto.PutResultProto;
import com.google.android.icing.proto.ResetResultProto;
import com.google.android.icing.proto.SchemaProto;
import com.google.android.icing.proto.SchemaTypeConfigProto;
import com.google.android.icing.proto.SetSchemaResultProto;
import com.google.android.icing.proto.StatusProto;
import com.google.android.icing.proto.StorageInfoProto;
import com.google.android.icing.proto.StorageInfoResultProto;
import com.google.android.icing.proto.TermMatchType;
import com.google.android.icing.protobuf.ByteString;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.MoreExecutors;

import org.jspecify.annotations.NonNull;
import org.junit.After;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

@SuppressWarnings({"GuardedBy", "deprecation"})
public class AppSearchImplTest {
    /**
     * Always trigger optimize in this class. OptimizeStrategy will be tested in its own test class.
     */
    private static final OptimizeStrategy ALWAYS_OPTIMIZE = optimizeInfo -> true;

    private static final StatusProto OK =
            StatusProto.newBuilder().setCode(StatusProto.Code.OK).build();
    private static final StatusProto ERROR =
            StatusProto.newBuilder().setCode(StatusProto.Code.INTERNAL).build();

    @Rule
    public final RuleChain mRuleChain = AppSearchTestUtils.createCommonTestRules();

    @Rule
    public TemporaryFolder mTemporaryFolder = new TemporaryFolder();
    private File mAppSearchDir;

    private final Context mContext = ApplicationProvider.getApplicationContext();

    // The caller access for this package
    private final CallerAccess mSelfCallerAccess = new CallerAccess(mContext.getPackageName());

    private AppSearchImpl mAppSearchImpl;
    private AppSearchConfig mUnlimitedConfig = new AppSearchConfigImpl(
            new UnlimitedLimitConfig(),
            new LocalStorageIcingOptionsConfig()
    );

    @Mock
    private IcingSearchEngine mMockIcingSearchEngine;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mAppSearchDir = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);
    }

    @After
    public void tearDown() {
        mAppSearchImpl.close();
    }

    @Test
    public void testAddDocumentTypePrefix() {
        DocumentProto insideDocument = DocumentProto.newBuilder()
                .setUri("inside-id")
                .setSchema("type")
                .setNamespace("namespace")
                .build();
        DocumentProto documentProto = DocumentProto.newBuilder()
                .setUri("id")
                .setSchema("type")
                .setNamespace("namespace")
                .addProperties(PropertyProto.newBuilder().addDocumentValues(insideDocument))
                .build();

        DocumentProto expectedInsideDocument = DocumentProto.newBuilder()
                .setUri("inside-id")
                .setSchema("package$databaseName/type")
                .setNamespace("package$databaseName/namespace")
                .build();
        DocumentProto expectedDocumentProto = DocumentProto.newBuilder()
                .setUri("id")
                .setSchema("package$databaseName/type")
                .setNamespace("package$databaseName/namespace")
                .addProperties(PropertyProto.newBuilder().addDocumentValues(expectedInsideDocument))
                .build();

        DocumentProto.Builder actualDocument = documentProto.toBuilder();
        addPrefixToDocument(actualDocument, createPrefix("package",
                "databaseName"));
        assertThat(actualDocument.build()).isEqualTo(expectedDocumentProto);
    }

    @Test
    public void testReset() throws Exception {
        // Insert schema
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("Type1").build(),
                new AppSearchSchema.Builder("Type2").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert a valid doc
        GenericDocument validDoc =
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                validDoc,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query it via global query. We use the same code again later so this is to make sure we
        // have our global query configured right.
        SearchResultPage results = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                new SearchSpec.Builder().addFilterSchemas("Type1").build(),
                mSelfCallerAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(results.getResults()).hasSize(1);
        assertThat(results.getResults().get(0).getGenericDocument()).isEqualTo(validDoc);

        // Create a doc with a malformed namespace
        DocumentProto invalidDoc = DocumentProto.newBuilder()
                .setNamespace("invalidNamespace")
                .setUri("id2")
                .setSchema(mContext.getPackageName() + "$database1/Type1")
                .build();
        AppSearchException e = assertThrows(
                AppSearchException.class,
                () -> PrefixUtil.getPrefix(invalidDoc.getNamespace()));
        assertThat(e).hasMessageThat().isEqualTo(
                "The prefixed value \"invalidNamespace\" doesn't contain a valid database name");

        // Insert the invalid doc with an invalid namespace right into icing
        PutResultProto putResultProto = mAppSearchImpl.mIcingSearchEngineLocked.put(invalidDoc);
        assertThat(putResultProto.getStatus().getCode()).isEqualTo(StatusProto.Code.OK);

        // Initialize AppSearchImpl. This should cause a reset.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir, new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_INTERNAL_ERROR);
        assertThat(initStats.hasDeSync()).isFalse();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeSchemaStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeDocumentStoreDataStatus())
                .isEqualTo(InitializeStats.DOCUMENT_STORE_DATA_STATUS_NO_DATA_LOSS);
        assertThat(initStats.hasReset()).isTrue();
        assertThat(initStats.getResetStatusCode()).isEqualTo(AppSearchResult.RESULT_OK);

        // Make sure all our data is gone
        assertThat(mAppSearchImpl.getSchema(
                        /*packageName=*/mContext.getPackageName(),
                        /*databaseName=*/"database1",
                        /*callerAccess=*/mSelfCallerAccess,
                /*callStatsBuilder=*/null)
                .getSchemas())
                .isEmpty();
        results = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                new SearchSpec.Builder().addFilterSchemas("Type1").build(),
                mSelfCallerAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(results.getResults()).isEmpty();

        // Make sure the index can now be used successfully
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                Collections.singletonList(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert a valid doc
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                validDoc,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query it via global query.
        results = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                new SearchSpec.Builder().addFilterSchemas("Type1").build(),
                mSelfCallerAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(results.getResults()).hasSize(1);
        assertThat(results.getResults().get(0).getGenericDocument()).isEqualTo(validDoc);
    }

    @Test
    public void testResetNativeInitFails_retryWithoutReset() throws Exception {
        // Setup Icing mock to fail the first init call, but then succeed
        setUpSuccessfulMocksForCreation();
        InitializeResultProto failedInit =
                InitializeResultProto.newBuilder().setStatus(ERROR).build();
        InitializeResultProto okInit =
                InitializeResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.initialize()).thenReturn(failedInit, okInit);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_OK);
        assertThat(initStats.hasReset()).isFalse();
    }

    @Test
    public void testResetNativeGetSchemaFails_retryWithoutReset() throws Exception {
        // Setup Icing mock to fail the first getSchema call, but then succeed
        setUpSuccessfulMocksForCreation();
        GetSchemaResultProto failedGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(ERROR).build();
        GetSchemaResultProto successGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getSchema()).thenReturn(failedGetSchema, successGetSchema);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_OK);
        assertThat(initStats.hasReset()).isFalse();
    }

    @Test
    public void testResetNativeGetStorageInfoFails_retryWithoutReset() throws Exception {
        // Setup Icing mock to fail the first getStorageInfo call, but then succeed
        setUpSuccessfulMocksForCreation();
        StorageInfoResultProto failedGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(ERROR).build();
        StorageInfoResultProto successGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getStorageInfo()).thenReturn(
                failedGetStorageInfo, successGetStorageInfo);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_OK);
        assertThat(initStats.hasReset()).isFalse();
    }

    @Test
    public void testResetNativeInitExhaustsRetries_resets() throws Exception {
        // Setup Icing mock to fail the first three init calls, but then succeed (if ever called
        // after)
        setUpSuccessfulMocksForCreation();
        InitializeResultProto failedInit =
                InitializeResultProto.newBuilder().setStatus(ERROR).build();
        InitializeResultProto okInit =
                InitializeResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.initialize()).thenReturn(
                failedInit, failedInit, failedInit, okInit);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_INTERNAL_ERROR);
        assertThat(initStats.hasReset()).isTrue();
    }

    @Test
    public void testResetNativeGetSchemaExhaustsRetries_resets() throws Exception {
        // Setup Icing mock to fail the three getSchema call, but then succeed (if ever called).
        setUpSuccessfulMocksForCreation();
        GetSchemaResultProto failedGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(ERROR).build();
        GetSchemaResultProto successGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getSchema()).thenReturn(
                failedGetSchema, failedGetSchema, failedGetSchema, successGetSchema);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_INTERNAL_ERROR);
        assertThat(initStats.hasReset()).isTrue();
    }

    @Test
    public void testResetNativeGetStorageInfoExhaustsRetries_resets() throws Exception {
        // Setup Icing mock to fail the first three getStorageInfo calls, but then succeed (if ever
        // called again)
        setUpSuccessfulMocksForCreation();

        StorageInfoResultProto failedGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(ERROR).build();
        StorageInfoResultProto successGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getStorageInfo()).thenReturn(
                failedGetStorageInfo, failedGetStorageInfo, failedGetStorageInfo,
                successGetStorageInfo);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_INTERNAL_ERROR);
        assertThat(initStats.hasReset()).isTrue();
    }

    @Test
    public void testResetNativeCallsExhaustsRetries_resets() throws Exception {
        // Setup Icing mock to fail the first call for all native apis. This will exceed the max
        // retry limit and trigger a reset.
        setUpSuccessfulMocksForCreation();
        InitializeResultProto failedInit =
                InitializeResultProto.newBuilder().setStatus(ERROR).build();
        InitializeResultProto okInit =
                InitializeResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.initialize()).thenReturn(failedInit, okInit);

        GetSchemaResultProto failedGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(ERROR).build();
        GetSchemaResultProto successGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getSchema()).thenReturn(
                failedGetSchema, successGetSchema);

        StorageInfoResultProto failedGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(ERROR).build();
        StorageInfoResultProto successGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getStorageInfo()).thenReturn(
                failedGetStorageInfo, successGetStorageInfo);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder().setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_INTERNAL_ERROR);
        assertThat(initStats.hasReset()).isTrue();
    }

    @Test
    public void testReset_withBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                 new AppSearchUserPlugins.Builder().setRevocableFileDescriptorStore(
                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        File blobFilesDir = new File(mAppSearchDir, "blob_dir/blob_files");

        // Insert schema
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("Type1").build(),
                new AppSearchSchema.Builder("Type2").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert a valid doc
        GenericDocument validDoc =
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                validDoc,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        // Query it via global query. We use the same code again later so this is to make sure we
        // have our global query configured right.
        SearchResultPage results = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                new SearchSpec.Builder().addFilterSchemas("Type1").build(),
                mSelfCallerAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(results.getResults()).hasSize(1);
        assertThat(results.getResults().get(0).getGenericDocument()).isEqualTo(validDoc);

        // Put a blob
        byte[] blobData = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] blobDigest = calculateDigest(blobData);
        AppSearchBlobHandle blobHandle = AppSearchBlobHandle.createWithSha256(
                blobDigest, mContext.getPackageName(), "database1", "namespace1");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob(
                mContext.getPackageName(), "database1", blobHandle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/ null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(blobData);
            outputStream.flush();
        }
        // Commit and read the blob.
        mAppSearchImpl.commitBlob(mContext.getPackageName(), "database1", blobHandle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/ null);
        byte[] readBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd = mAppSearchImpl.openReadBlob(
                mContext.getPackageName(), "database1", blobHandle,
                mSelfCallerAccess,
                /*callStatsBuilder=*/ null);
                InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(readBytes);
        }
        assertThat(readBytes).isEqualTo(blobData);
        // Check that the blob file is created by AppSearch.
        if (Flags.enableAppSearchManageBlobFiles()) {
            assertThat(blobFilesDir.list()).asList().hasSize(1);
        }

        // Create a doc with a malformed namespace
        DocumentProto invalidDoc = DocumentProto.newBuilder()
                .setNamespace("invalidNamespace")
                .setUri("id2")
                .setSchema(mContext.getPackageName() + "$database1/Type1")
                .build();
        AppSearchException e = assertThrows(
                AppSearchException.class,
                () -> PrefixUtil.getPrefix(invalidDoc.getNamespace()));
        assertThat(e).hasMessageThat().isEqualTo(
                "The prefixed value \"invalidNamespace\" doesn't contain a valid database name");

        // Insert the invalid doc with an invalid namespace right into icing
        PutResultProto putResultProto = mAppSearchImpl.mIcingSearchEngineLocked.put(invalidDoc);
        assertThat(putResultProto.getStatus().getCode()).isEqualTo(StatusProto.Code.OK);

        // Initialize AppSearchImpl. This should cause a reset.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder)
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_INTERNAL_ERROR);
        assertThat(initStats.hasDeSync()).isFalse();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeSchemaStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeDocumentStoreDataStatus())
                .isEqualTo(InitializeStats.DOCUMENT_STORE_DATA_STATUS_NO_DATA_LOSS);
        assertThat(initStats.hasReset()).isTrue();
        assertThat(initStats.getResetStatusCode()).isEqualTo(AppSearchResult.RESULT_OK);

        // Make sure all our data is gone
        assertThat(mAppSearchImpl.getSchema(
                        /*packageName=*/mContext.getPackageName(),
                        /*databaseName=*/"database1",
                        /*callerAccess=*/mSelfCallerAccess,
                /*callStatsBuilder=*/null)
                .getSchemas())
                .isEmpty();
        results = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                new SearchSpec.Builder().addFilterSchemas("Type1").build(),
                mSelfCallerAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(results.getResults()).isEmpty();

        // Make sure blob files are deleted.
        if (Flags.enableAppSearchManageBlobFiles()) {
            assertThat(blobFilesDir.list()).isEmpty();
        }

        // Make sure the index can now be used successfully
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                Collections.singletonList(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert a valid doc
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                validDoc,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        // Query it via global query.
        results = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                new SearchSpec.Builder().addFilterSchemas("Type1").build(),
                mSelfCallerAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(results.getResults()).hasSize(1);
        assertThat(results.getResults().get(0).getGenericDocument()).isEqualTo(validDoc);

        // Put a blob
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob(
                mContext.getPackageName(), "database1", blobHandle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/ null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(blobData);
            outputStream.flush();
        }
        // Commit and read the blob.
        mAppSearchImpl.commitBlob(mContext.getPackageName(), "database1", blobHandle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/ null);
        readBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd = mAppSearchImpl.openReadBlob(
                mContext.getPackageName(), "database1", blobHandle,
                mSelfCallerAccess,
                /*callStatsBuilder=*/ null);
                InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(readBytes);
        }
        assertThat(readBytes).isEqualTo(blobData);
        // Check that the blob file is created by AppSearch.
        if (Flags.enableAppSearchManageBlobFiles()) {
            assertThat(blobFilesDir.list()).asList().hasSize(1);
        }
    }

    @Test
    public void testResetVisibilityStore() throws Exception {
        // Setup Icing mock to success to all calls in initialize expect the setSchema call of
        // VisibilityStore.
        InitializeResultProto okInit =
                InitializeResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.initialize()).thenReturn(okInit);

        GetSchemaResultProto successGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getSchema()).thenReturn(successGetSchema);
        when(mMockIcingSearchEngine.getSchemaForDatabase(any())).thenReturn(successGetSchema);

        StorageInfoResultProto successGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getStorageInfo()).thenReturn(successGetStorageInfo);

        // Setup Icing mock to fail the first time setSchema call for visibility type. Success to
        // the second time setSchema call which is after the reset.
        SetSchemaResultProto failedSetSchemaResult =
                SetSchemaResultProto.newBuilder().setStatus(ERROR).build();
        SetSchemaResultProto okSetSchemaResult =
                SetSchemaResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.setSchemaWithRequestProto(any()))
                .thenReturn(failedSetSchemaResult, okSetSchemaResult);

        ResetResultProto successReset =
                ResetResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.reset()).thenReturn(successReset);

        PersistToDiskResultProto successPersist =
                PersistToDiskResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.persistToDisk(any())).thenReturn(successPersist);

        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // Initializing with a custom icing instance will cause AppSearch to assume
        // isVmEnabled. This will enable both database-scoped operations and init retries.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder()
                                .setInitStatsBuilder(initStatsBuilder)
                                .setIcingSearchEngine(mMockIcingSearchEngine).build(),
                        ALWAYS_OPTIMIZE);

        // Check recovery state
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats).isNotNull();
        assertThat(initStats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_INTERNAL_ERROR);
        assertThat(initStats.hasReset()).isTrue();
    }

    @Test
    public void testQueryEmptyDatabase() throws Exception {
        SearchSpec searchSpec =
                new SearchSpec.Builder().setTermMatch(TermMatchType.Code.PREFIX_VALUE).build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package", "EmptyDatabase", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).isEmpty();
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_CLIENT_SIDE_PAGINATION)
    public void testQueryWithPageSizeLimit() throws Exception {
        IcingSearchEngineOptions icingOptions =
                IcingSearchEngineOptions.newBuilder(mUnlimitedConfig.toIcingSearchEngineOptions(
                                mAppSearchDir.getAbsolutePath(),  /* isVmEnabled= */ false))
                        .setEnableStrictPageByteSizeLimit(true)
                        .build();
        IcingSearchEngine icingSearchEngine = new IcingSearchEngine(icingOptions);
        AppSearchConfig appSearchConfig = new AppSearchConfigImpl(
                new UnlimitedLimitConfig(),
                new LocalStorageIcingOptionsConfig()
        ) {
            @Override
            // Set a very small page byte size limit -- this means that each search result page
            // would normally be able to fit one result only.
            public int getMaxPageBytesLimit() {
                return 1;
            }
        };
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                appSearchConfig,
                new AppSearchUserPlugins.Builder()
                        .setIcingSearchEngine(icingSearchEngine).build(),
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schema = ImmutableList.of(AppSearchEmail.SCHEMA);
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert 12 documents
        for (int i = 0; i < 12; i++) {
            AppSearchEmail email =
                    new AppSearchEmail.Builder("namespace", "id" + i)
                            .setFrom("from@example.com")
                            .setTo("to1@example.com", "to2@example.com")
                            .setSubject("testPut example")
                            .setBody("This is the body of the testPut email")
                            .build();
            mAppSearchImpl.putDocument(
                    "package1",
                    "database1",
                    email,
                    /*sendChangeNotifications=*/ false,
                    /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        }

        // Search for the documents with requested page size of 5, 5 documents should be returned
        // despite the page byte-size limit
        SearchSpec searchSpec =
                new SearchSpec.Builder().setTermMatch(
                        TermMatchType.Code.PREFIX_VALUE).setResultCountPerPage(5).build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(5);
        assertThat(searchResultPage.getNextPageToken()).isNotEqualTo(
                SearchResultPage.EMPTY_PAGE_TOKEN);

        // Do getNextPage. A full page of 5 results should be returned again.
        searchResultPage = mAppSearchImpl.getNextPage("package1",
                searchResultPage.getNextPageToken(),
                /*maxResults=*/ Integer.MAX_VALUE,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(5);
        assertThat(searchResultPage.getNextPageToken()).isNotEqualTo(
                SearchResultPage.EMPTY_PAGE_TOKEN);

        // Do getNextPage one last time. Only 2 results should remain, and getNextPageToken should
        // be invalid after this call.
        searchResultPage = mAppSearchImpl.getNextPage("package1",
                searchResultPage.getNextPageToken(),
                /*maxResults=*/ Integer.MAX_VALUE,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getNextPageToken()).isEqualTo(
                SearchResultPage.EMPTY_PAGE_TOKEN);
    }

    @Test
    public void testBatchPut_emptyList_noDocInserted() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert no documents
        List<GenericDocument> documents = new ArrayList<>();

        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package1",
                "database1",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                PersistType.Code.LITE,
                /*callStatsBuilder=*/ null);

        assertThat(resultBuilder.build().getAll()).isEmpty();
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        assertThat(searchResultPage.getResults()).isEmpty();
    }

    @Test
    public void testBatchPut_docsInsertedCorrectly() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package1",
                        "database1",
                        schema1,
                        /* visibilityConfigs= */ Collections.emptyList(),
                        /* accountPropertyPaths= */ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert three package1 documents
        long currentTimeMillis = System.currentTimeMillis();
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace", "id1", "schema1")
                        .setCreationTimestampMillis(currentTimeMillis)
                        .setTtlMillis(10000)
                        .build();
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "schema1")
                        .setCreationTimestampMillis(currentTimeMillis)
                        .setTtlMillis(5000)
                        .build();
        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "schema1").build();
        List<GenericDocument> documents = Arrays.asList(document1, document2, document3);

        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> batchResultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package1",
                "database1",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                batchResultBuilder,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                PersistType.Code.LITE,
                /* callStatsBuilder= */ null);
        AppSearchBatchResult<String, InternalPutDocumentResponse> batchResult =
                batchResultBuilder.build();

        // Check batchResult
        assertThat(batchResult.getSuccesses().keySet()).containsExactly("id1", "id2", "id3");
        assertThat(batchResult.getSuccesses().get("id1").getDocumentExpirationTimestampMillis())
                .isEqualTo(currentTimeMillis + 10000);
        assertThat(batchResult.getSuccesses().get("id2").getDocumentExpirationTimestampMillis())
                .isEqualTo(currentTimeMillis + 5000);
        assertThat(batchResult.getSuccesses().get("id3").getDocumentExpirationTimestampMillis())
                .isEqualTo(Long.MAX_VALUE);

        SearchSpec searchSpec =
                new SearchSpec.Builder().setTermMatch(TermMatchType.Code.PREFIX_VALUE).build();
        SearchResultPage searchResultPage =
                mAppSearchImpl.query(
                        "package1",
                        "database1",
                        "",
                        searchSpec,
                        /*callerAccess=*/ null,
                        /* logger= */ null,
                        /* callStatsBuilder= */ null);

        assertThat(searchResultPage.getResults()).hasSize(3);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document3);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(document2);
        assertThat(searchResultPage.getResults().get(2).getGenericDocument()).isEqualTo(document1);
    }

    @Test
    public void testBatchPut_docsInsertedCorrectly_withoutPersistToDisk() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert three package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        GenericDocument document3 = new GenericDocument.Builder<>("namespace", "id3",
                "schema1").build();
        List<GenericDocument> documents = Arrays.asList(document1, document2, document3);

        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> batchResultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package1",
                "database1",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                batchResultBuilder,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                // Specify UNKNOWN PersistType to indicate not to call persistToDisk at the end.
                PersistType.Code.UNKNOWN,
                /*callStatsBuilder=*/ null);
        AppSearchBatchResult<String, InternalPutDocumentResponse> batchResult =
                batchResultBuilder.build();

        // Check batchResult
        assertThat(batchResult.getSuccesses().keySet()).containsExactly("id1", "id2", "id3");

        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        assertThat(searchResultPage.getResults()).hasSize(3);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document3);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(document2);
        assertThat(searchResultPage.getResults().get(2).getGenericDocument()).isEqualTo(document1);
    }

    /**
     * TODO(b/169883602): This should be an integration test at the cts-level. This is a
     * short-term test until we have official support for multiple-apps indexing at once.
     */
    @Test
    public void testQueryWithMultiplePackages_noPackageFilters() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package2 schema
        List<AppSearchSchema> schema2 =
                ImmutableList.of(new AppSearchSchema.Builder("schema2").build());
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database2",
                schema2,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package1 document
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "schema1")
                .build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // No query filters specified, package2 shouldn't be able to query for package1's documents.
        SearchSpec searchSpec =
                new SearchSpec.Builder().setTermMatch(TermMatchType.Code.PREFIX_VALUE).build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package2", "database2", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).isEmpty();

        // Insert package2 document
        document = new GenericDocument.Builder<>("namespace", "id", "schema2").build();
        mAppSearchImpl.putDocument(
                "package2",
                "database2",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // No query filters specified. package2 should only get its own documents back.
        searchResultPage = mAppSearchImpl.query("package2", "database2", "", searchSpec,
                /*callerAccess=*/ null,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document);
    }

    /**
     * TODO(b/169883602): This should be an integration test at the cts-level. This is a
     * short-term test until we have official support for multiple-apps indexing at once.
     */
    @Test
    public void testQueryWithMultiplePackages_withPackageFilters() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package2 schema
        List<AppSearchSchema> schema2 =
                ImmutableList.of(new AppSearchSchema.Builder("schema2").build());
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database2",
                schema2,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package1 document
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // "package1" filter specified, but package2 shouldn't be able to query for package1's
        // documents.
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1")
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package2", "database2", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).isEmpty();

        // Insert package2 document
        document = new GenericDocument.Builder<>("namespace", "id", "schema2").build();
        mAppSearchImpl.putDocument(
                "package2",
                "database2",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // "package2" filter specified, package2 should only get its own documents back.
        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package2")
                .build();
        searchResultPage = mAppSearchImpl.query("package2", "database2", "", searchSpec,
                /*callerAccess=*/ null,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document);
    }

    @Test
    public void testGlobalQuery_emptyPackage() throws Exception {
        SearchSpec searchSpec =
                new SearchSpec.Builder().setTermMatch(TermMatchType.Code.PREFIX_VALUE).build();
        SearchResultPage searchResultPage = mAppSearchImpl.globalQuery(
                /*queryExpression=*/"",
                searchSpec,
                new CallerAccess(/*callingPackageName=*/""),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).isEmpty();
    }

    @Test
    public void testGlobalQuery_withJoin_packageFilter() throws Exception {
        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        // We need to share across packages
        VisibilityChecker mockVisibilityChecker = createMockVisibilityChecker(true);
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Insert package1 schema
        List<AppSearchSchema> personSchema =
                ImmutableList.of(new AppSearchSchema.Builder("personSchema").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                personSchema,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        AppSearchSchema.StringPropertyConfig personField =
                new AppSearchSchema.StringPropertyConfig.Builder("personId")
                        .setJoinableValueType(AppSearchSchema.StringPropertyConfig
                                .JOINABLE_VALUE_TYPE_QUALIFIED_ID).build();
        // Insert package2 schema
        List<AppSearchSchema> callSchema =
                ImmutableList.of(new AppSearchSchema.Builder("callSchema")
                        .addProperty(personField).build());
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database2",
                callSchema,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        List<AppSearchSchema> textSchema =
                ImmutableList.of(new AppSearchSchema.Builder("textSchema")
                        .addProperty(personField).build());
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package3",
                "database3",
                textSchema,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package1 document
        GenericDocument person = new GenericDocument.Builder<>("namespace", "id",
                "personSchema")
                .build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                person,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Insert package2 document
        GenericDocument call =
                new GenericDocument.Builder<>("namespace", "id", "callSchema")
                        .setPropertyString("personId", "package1$database1/namespace#id").build();
        mAppSearchImpl.putDocument(
                "package2",
                "database2",
                call,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Insert package3 document
        GenericDocument text =
                new GenericDocument.Builder<>("namespace", "id", "textSchema")
                        .setPropertyString("personId", "package1$database1/namespace#id").build();
        mAppSearchImpl.putDocument(
                "package3",
                "database3",
                text,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Filter on parent spec only
        SearchSpec nested = new SearchSpec.Builder()
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .build();
        JoinSpec join = new JoinSpec.Builder("personId").setNestedSearch("", nested).build();

        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1")
                .setJoinSpec(join)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.globalQuery("", searchSpec,
                new CallerAccess("package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        SearchResult result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).hasSize(2);

        // Filter on neither
        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .setJoinSpec(join)
                .build();
        searchResultPage = mAppSearchImpl.globalQuery("", searchSpec,
                new CallerAccess("package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(3);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(call);
        assertThat(searchResultPage.getResults().get(2).getGenericDocument()).isEqualTo(text);
        result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).hasSize(2);

        // Filter on child spec only
        nested = new SearchSpec.Builder()
                .addFilterPackageNames("package2")
                .build();
        join = new JoinSpec.Builder("personId")
                .setNestedSearch("", nested)
                .build();

        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .setJoinSpec(join)
                .build();
        searchResultPage = mAppSearchImpl.globalQuery("", searchSpec,
                new CallerAccess("package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(3);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(call);
        assertThat(searchResultPage.getResults().get(2).getGenericDocument()).isEqualTo(text);
        result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).hasSize(1);
        assertThat(result.getJoinedResults().get(0).getGenericDocument()).isEqualTo(call);

        // Filter on both
        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1")
                .setJoinSpec(join)
                .build();
        searchResultPage = mAppSearchImpl.globalQuery("", searchSpec,
                new CallerAccess("package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).hasSize(1);
        assertThat(result.getJoinedResults().get(0).getGenericDocument()).isEqualTo(call);
    }

    @Test
    public void testQueryInvalidPackages_withJoin() throws Exception {
        // Make sure that local queries with joinspecs including package filters don't access
        // other packages.

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        // We need to share across packages
        VisibilityChecker mockVisibilityChecker = createMockVisibilityChecker(true);
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        AppSearchSchema.StringPropertyConfig personField =
                new AppSearchSchema.StringPropertyConfig.Builder("personId")
                        .setJoinableValueType(
                                AppSearchSchema.StringPropertyConfig
                                        .JOINABLE_VALUE_TYPE_QUALIFIED_ID)
                        .build();

        // Insert package1 schema
        List<AppSearchSchema> personAndCallSchema =
                ImmutableList.of(new AppSearchSchema.Builder("personSchema").build(),
                        new AppSearchSchema.Builder("callSchema")
                                .addProperty(personField).build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                personAndCallSchema,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package2 schema
        List<AppSearchSchema> callSchema =
                ImmutableList.of(new AppSearchSchema.Builder("callSchema")
                        .addProperty(personField).build());
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database2",
                callSchema,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package1 document
        GenericDocument person = new GenericDocument.Builder<>("namespace", "person",
                "personSchema")
                .build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                person,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument call1 = new GenericDocument.Builder<>("namespace", "id1", "callSchema")
                .setPropertyString("personId", "package1$database1/namespace#person").build();
        GenericDocument call2 = new GenericDocument.Builder<>("namespace", "id2", "callSchema")
                .setPropertyString("personId", "package1$database1/namespace#person").build();

        // Insert package1 action document
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                call1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Insert package2 action document
        mAppSearchImpl.putDocument(
                "package2",
                "database2",
                call2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Invalid parent spec filter
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1", "package2")
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        // Only package1 documents should be returned
        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(call1);

        // Valid parent spec filter with invalid child spec filter
        SearchSpec nested = new SearchSpec.Builder()
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .addFilterPackageNames("package1", "package2")
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .build();
        JoinSpec join = new JoinSpec.Builder("personId").setNestedSearch("", nested).build();
        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1")
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .setJoinSpec(join)
                .build();
        searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Only package1 documents should be returned, for both the outer and nested searches
        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(call1);
        SearchResult result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).hasSize(1);
        assertThat(result.getJoinedResults().get(0).getGenericDocument()).isEqualTo(call1);

        // Valid parent spec, but child spec package filters only contain other packages
        nested = new SearchSpec.Builder()
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .addFilterPackageNames("package2", "package3")
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .build();
        join = new JoinSpec.Builder("personId").setNestedSearch("", nested).build();
        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1")
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .setJoinSpec(join)
                .build();
        searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Package1 documents should be returned, but no packages should be joined
        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(call1);
        result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).isEmpty();

        // Valid parent spec, empty child spec package filters
        nested = new SearchSpec.Builder()
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .build();
        join = new JoinSpec.Builder("personId").setNestedSearch("", nested).build();
        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1")
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .setJoinSpec(join)
                .build();
        searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Only package1 documents should be returned, for both the outer and nested searches
        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(call1);
        result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).hasSize(1);
        assertThat(result.getJoinedResults().get(0).getGenericDocument()).isEqualTo(call1);

        // Valid parent spec filter with valid child spec filter
        nested = new SearchSpec.Builder().build();
        join = new JoinSpec.Builder("personId").setNestedSearch("", nested).build();
        searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .addFilterPackageNames("package1")
                .setRankingStrategy(SearchSpec.RANKING_STRATEGY_CREATION_TIMESTAMP)
                .setOrder(SearchSpec.ORDER_ASCENDING)
                .setJoinSpec(join)
                .build();
        searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        // Should work as expected
        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(person);
        assertThat(searchResultPage.getResults().get(1).getGenericDocument()).isEqualTo(call1);
        result = searchResultPage.getResults().get(0);
        assertThat(result.getJoinedResults()).hasSize(1);
        assertThat(result.getJoinedResults().get(0).getGenericDocument()).isEqualTo(call1);
    }

    @Test
    public void testSearchSuggestion() throws Exception {
        // Insert schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);

        // Insert three documents.
        GenericDocument doc1 = new GenericDocument.Builder<>("namespace", "id1", "type")
                .setPropertyString("body", "termOne")
                .build();
        GenericDocument doc2 = new GenericDocument.Builder<>("namespace", "id2", "type")
                .setPropertyString("body", "termOne termTwo")
                .build();
        GenericDocument doc3 = new GenericDocument.Builder<>("namespace", "id3", "type")
                .setPropertyString("body", "termOne termTwo termThree")
                .build();
        mAppSearchImpl.putDocument("package", "database", doc1,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument("package", "database", doc2,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument("package", "database", doc3,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        List<SearchSuggestionResult> suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).hasSize(3);
        assertThat(suggestions.get(0).getSuggestedResult()).isEqualTo("termone");
        assertThat(suggestions.get(1).getSuggestedResult()).isEqualTo("termtwo");
        assertThat(suggestions.get(2).getSuggestedResult()).isEqualTo("termthree");

        // Set total result count to be 2.
        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/2).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).hasSize(2);
        assertThat(suggestions.get(0).getSuggestedResult()).isEqualTo("termone");
        assertThat(suggestions.get(1).getSuggestedResult()).isEqualTo("termtwo");
    }

    @Test
    public void testSearchSuggestion_removeDocument() throws Exception {
        // Insert schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);

        // Insert a document.
        GenericDocument doc1 = new GenericDocument.Builder<>("namespace", "id1", "type")
                .setPropertyString("body", "termOne")
                .build();
        mAppSearchImpl.putDocument("package", "database", doc1,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        List<SearchSuggestionResult> suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).hasSize(1);
        assertThat(suggestions.get(0).getSuggestedResult()).isEqualTo("termone");

        // Remove the document.
        mAppSearchImpl.remove("package", "database", "namespace", "id1",
                /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);

        // Now we cannot find any suggestion
        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).isEmpty();
    }

    @Test
    public void testSearchSuggestion_replaceDocument() throws Exception {
        // Insert schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);

        // Insert a document.
        GenericDocument doc1 = new GenericDocument.Builder<>("namespace", "id1", "type")
                .setPropertyString("body", "tart two three")
                .build();
        mAppSearchImpl.putDocument("package", "database", doc1,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        SearchSuggestionResult tartResult =
                new SearchSuggestionResult.Builder().setSuggestedResult("tart").build();
        SearchSuggestionResult twoResult =
                new SearchSuggestionResult.Builder().setSuggestedResult("two").build();
        SearchSuggestionResult threeResult =
                new SearchSuggestionResult.Builder().setSuggestedResult("three").build();
        SearchSuggestionResult twistResult =
                new SearchSuggestionResult.Builder().setSuggestedResult("twist").build();
        List<SearchSuggestionResult> suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).containsExactly(tartResult, twoResult, threeResult);

        // replace the document with two terms.
        GenericDocument replaceDocument = new GenericDocument.Builder<>("namespace", "id1", "type")
                .setPropertyString("body", "twist three")
                .build();
        mAppSearchImpl.putDocument("package", "database", replaceDocument,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now we cannot find any suggestion
        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).containsExactly(twistResult, threeResult);
    }

    @Test
    public void testSearchSuggestion_namespaceFilter() throws Exception {
        // Insert schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);

        // Insert three documents.
        GenericDocument doc1 = new GenericDocument.Builder<>("namespace1", "id1", "type")
                .setPropertyString("body", "term1")
                .build();
        GenericDocument doc2 = new GenericDocument.Builder<>("namespace2", "id2", "type")
                .setPropertyString("body", "term1 term2")
                .build();
        GenericDocument doc3 = new GenericDocument.Builder<>("namespace3", "id3", "type")
                .setPropertyString("body", "term1 term2 term3")
                .build();

        mAppSearchImpl.putDocument("package", "database", doc1,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument("package", "database", doc2,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument("package", "database", doc3,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        List<SearchSuggestionResult> suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10)
                        .addFilterNamespaces("namespace1").build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).hasSize(1);
        assertThat(suggestions.get(0).getSuggestedResult()).isEqualTo("term1");

        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10)
                        .addFilterNamespaces("namespace1", "namespace2")
                        .build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).hasSize(2);
        assertThat(suggestions.get(0).getSuggestedResult()).isEqualTo("term1");
        assertThat(suggestions.get(1).getSuggestedResult()).isEqualTo("term2");
    }

    @Ignore("b/273733335")
    @Test
    public void testSearchSuggestion_invalidPrefix() throws Exception {
        // Insert schema just put something in the AppSearch to make it searchable.
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        GenericDocument doc = new GenericDocument.Builder<>("namespace1", "id1", "type")
                .setPropertyString("body", "term1")
                .build();
        mAppSearchImpl.putDocument("package", "database", doc,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        List<SearchSuggestionResult> suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t:",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).isEmpty();
        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t-",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).isEmpty();
        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"t  ",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).isEmpty();
        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"{t}",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).isEmpty();
        suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/"(t)",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                new CallerAccess("package"),
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).isEmpty();
    }

    @Test
    public void testSearchSuggestion_emptyPrefix() throws Exception {
        // Insert schema just put something in the AppSearch to make it searchable.
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        GenericDocument doc = new GenericDocument.Builder<>("namespace1", "id1", "type")
                .setPropertyString("body", "term1")
                .build();
        mAppSearchImpl.putDocument("package", "database", doc,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.searchSuggestion(
                        "package",
                        "database",
                        /*suggestionQueryExpression=*/"",
                        new SearchSuggestionSpec.Builder(/*totalResultCount=*/10)
                                .addFilterNamespaces("namespace1")
                                .build(),
                        new CallerAccess("package"),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_INVALID_ARGUMENT);
        assertThat(e).hasMessageThat().contains("suggestionQueryExpression cannot be empty.");
    }

    @Test
    public void testGetNextPageToken_query() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();
        searchResultPage = mAppSearchImpl.getNextPage("package1", nextPageToken,
                /*maxResults=*/ Integer.MAX_VALUE,
                /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document1);
    }

    @Test
    public void testGetNextPageWithDifferentPackage_query() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();

        // Try getting next page with the wrong package, package2
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getNextPage("package2",
                        nextPageToken,
                        /*maxResults=*/ Integer.MAX_VALUE,
                        /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Package \"package2\" cannot use nextPageToken: " + nextPageToken);
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_SECURITY_ERROR);

        // Can continue getting next page for package1
        searchResultPage = mAppSearchImpl.getNextPage("package1", nextPageToken,
                /*maxResults=*/ Integer.MAX_VALUE,
                /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document1);
    }

    @Test
    public void testGetNextPageToken_globalQuery() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                searchSpec,
                new CallerAccess(/*callingPackageName=*/"package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();
        searchResultPage = mAppSearchImpl.getNextPage("package1", nextPageToken,
                /*maxResults=*/ Integer.MAX_VALUE,
                /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document1);
    }

    @Test
    public void testGetNextPageWithDifferentPackage_globalQuery() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                searchSpec,
                new CallerAccess(/*callingPackageName=*/"package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();

        // Try getting next page with the wrong package, package2
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getNextPage("package2", nextPageToken,
                        /*maxResults=*/ Integer.MAX_VALUE,
                        /*statsBuilder=*/ null,
                        /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Package \"package2\" cannot use nextPageToken: " + nextPageToken);
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_SECURITY_ERROR);

        // Can continue getting next page for package1
        searchResultPage = mAppSearchImpl.getNextPage("package1", nextPageToken,
                /*maxResults=*/ Integer.MAX_VALUE,
                /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document1);
    }

    @Test
    public void testInvalidateNextPageToken_query() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();

        // Invalidate the token
        mAppSearchImpl.invalidateNextPageToken("package1", nextPageToken,
                /*callStatsBuilder=*/null);

        // Can't get next page because we invalidated the token.
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getNextPage("package1", nextPageToken,
                        /*maxResults=*/ Integer.MAX_VALUE,
                        /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Package \"package1\" cannot use nextPageToken: " + nextPageToken);
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_SECURITY_ERROR);
    }

    @Test
    public void testInvalidateNextPageToken_zeroNextPageToken() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert one package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for 2 results per page, so all the results can fit in one page.
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(2) // make sure all the results can be returned in one page.
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // We only have one document indexed
        assertThat(searchResultPage.getResults()).hasSize(1);

        // nextPageToken should be 0 since there is no more results
        long nextPageToken = searchResultPage.getNextPageToken();
        assertThat(nextPageToken).isEqualTo(0);

        // Invalidate the token, no exception should be thrown
        mAppSearchImpl.invalidateNextPageToken("package1", nextPageToken,
                /*callStatsBuilder=*/null);
    }

    @Test
    public void testInvalidateNextPageTokenWithDifferentPackage_query() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package1", "database1", "",
                searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();

        // Try getting next page with the wrong package, package2
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.invalidateNextPageToken("package2",
                        nextPageToken,
                        /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Package \"package2\" cannot use nextPageToken: " + nextPageToken);
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_SECURITY_ERROR);

        // Can continue getting next page for package1
        searchResultPage = mAppSearchImpl.getNextPage("package1", nextPageToken,
                /*maxResults=*/ Integer.MAX_VALUE,
                /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document1);
    }

    @Test
    public void testInvalidateNextPageToken_globalQuery() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                searchSpec,
                new CallerAccess(/*callingPackageName=*/"package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();

        // Invalidate the token
        mAppSearchImpl.invalidateNextPageToken("package1", nextPageToken,
                /*callStatsBuilder=*/null);

        // Can't get next page because we invalidated the token.
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getNextPage("package1", nextPageToken,
                        /*maxResults=*/ Integer.MAX_VALUE,
                        /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Package \"package1\" cannot use nextPageToken: " + nextPageToken);
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_SECURITY_ERROR);
    }

    @Test
    public void testInvalidateNextPageTokenWithDifferentPackage_globalQuery() throws Exception {
        // Insert package1 schema
        List<AppSearchSchema> schema1 =
                ImmutableList.of(new AppSearchSchema.Builder("schema1").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schema1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two package1 documents
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1",
                "schema1").build();
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2",
                "schema1").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Query for only 1 result per page
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setTermMatch(TermMatchType.Code.PREFIX_VALUE)
                .setResultCountPerPage(1)
                .build();
        SearchResultPage searchResultPage = mAppSearchImpl.globalQuery(
                /*queryExpression=*/ "",
                searchSpec,
                new CallerAccess(/*callingPackageName=*/"package1"),
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Document2 will come first because it was inserted last and default return order is
        // most recent.
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document2);

        long nextPageToken = searchResultPage.getNextPageToken();

        // Try getting next page with the wrong package, package2
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.invalidateNextPageToken("package2",
                        nextPageToken,
                        /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Package \"package2\" cannot use nextPageToken: " + nextPageToken);
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_SECURITY_ERROR);

        // Can continue getting next page for package1
        searchResultPage = mAppSearchImpl.getNextPage("package1", nextPageToken,
                /*maxResults=*/ Integer.MAX_VALUE,
                /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document1);
    }

    @Test
    public void testRemoveEmptyDatabase_noExceptionThrown() throws Exception {
        SearchSpec searchSpec =
                new SearchSpec.Builder().addFilterSchemas("FakeType").setTermMatch(
                        TermMatchType.Code.PREFIX_VALUE).build();
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "EmptyDatabase",
                "", searchSpec, deletedIds, /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(deletedIds).isEmpty();

        searchSpec =
                new SearchSpec.Builder().addFilterNamespaces("FakeNamespace").setTermMatch(
                        TermMatchType.Code.PREFIX_VALUE).build();
        mAppSearchImpl.removeByQuery("package", "EmptyDatabase",
                "", searchSpec, /*deletedIds=*/null, /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        assertThat(deletedIds).isEmpty();

        searchSpec = new SearchSpec.Builder().setTermMatch(TermMatchType.Code.PREFIX_VALUE).build();
        mAppSearchImpl.removeByQuery("package", "EmptyDatabase", "", searchSpec,
                /*deletedIds=*/null, /*statsBuilder=*/ null, /*callStatsBuilder=*/null);
        assertThat(deletedIds).isEmpty();
    }

    @Test
    public void testSetSchema() throws Exception {
        List<SchemaTypeConfigProto> existingSchemas =
                mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList();

        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());
        // Set schema Email to AppSearch database1
        SetSchemaStats.Builder schemaStatsBuilder =
                new SetSchemaStats.Builder("package", "database1");
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        schemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        schemaStatsBuilder,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats schemaStats = schemaStatsBuilder.build();
        assertThat(schemaStats.getSkippedIcingInteraction()).isFalse();

        // Create expected schemaType proto.
        SchemaProto expectedProto =
                SchemaProto.newBuilder()
                        .addTypes(
                                SchemaTypeConfigProto.newBuilder()
                                        .setSchemaType("package$database1/Email")
                                        .setDescription("")
                                        .setVersion(0))
                        .build();
        expectedProto = getSchemaProtoWithDatabase(expectedProto);

        List<SchemaTypeConfigProto> expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/* callStatsBuilder= */ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);
    }

    @Test
    public void testSetSchemaNoChanges_doesntInteractWithIcing() throws Exception {
        boolean canSkipIcingInteraction = mAppSearchImpl.enableEarlySetSchemaExit();

        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());
        // Set schema Email to AppSearch database1
        SetSchemaStats.Builder schemaStatsBuilder =
                new SetSchemaStats.Builder("package", "database1");
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        schemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        schemaStatsBuilder,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats schemaStats = schemaStatsBuilder.build();
        assertThat(schemaStats.getSkippedIcingInteraction()).isFalse();

        // Set the same schema again. We should not interact with Icing at all.
        schemaStatsBuilder =
                new SetSchemaStats.Builder("package", "database1");
        internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        schemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        schemaStatsBuilder,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        schemaStats = schemaStatsBuilder.build();
        assertThat(schemaStats.getSkippedIcingInteraction()).isEqualTo(canSkipIcingInteraction);
        assertThat(schemaStats.getNewTypeCount()).isEqualTo(0);
        assertThat(schemaStats.getDeletedTypeCount()).isEqualTo(0);
        assertThat(schemaStats.getCompatibleTypeChangeCount()).isEqualTo(0);
        assertThat(schemaStats.getIndexIncompatibleTypeChangeCount()).isEqualTo(0);
        assertThat(schemaStats.getBackwardsIncompatibleTypeChangeCount()).isEqualTo(0);
    }

    @Test
    public void testSetSchemaNoChangesWithAddVisibilityChange_updatesVisibilityConfig()
            throws Exception {
        boolean canSkipIcingInteraction = mAppSearchImpl.enableEarlySetSchemaExit();

        InternalVisibilityConfig visibilityConfig =
                new InternalVisibilityConfig.Builder("Email")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());
        // Set schema Email to AppSearch database1
        SetSchemaStats.Builder schemaStatsBuilder =
                new SetSchemaStats.Builder("package", "database1");
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        schemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        schemaStatsBuilder,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats schemaStats = schemaStatsBuilder.build();
        assertThat(schemaStats.getSkippedIcingInteraction()).isFalse();

        // Set the same schema again. We should not interact with Icing at all.
        schemaStatsBuilder = new SetSchemaStats.Builder("package", "database1");
        internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        schemas,
                        Collections.singletonList(visibilityConfig),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        schemaStatsBuilder,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        schemaStats = schemaStatsBuilder.build();
        assertThat(schemaStats.getSkippedIcingInteraction()).isEqualTo(canSkipIcingInteraction);

        String prefix = PrefixUtil.createPrefix("package", "database1");
        // assert the visibility document is saved.
        InternalVisibilityConfig expectedDocument =
                new InternalVisibilityConfig.Builder(prefix + "Email")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked.getVisibility(prefix + "Email"))
                .isEqualTo(expectedDocument);
        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        InternalVisibilityConfig actualDocument =
                VisibilityToDocumentConverter.createInternalVisibilityConfig(
                        mAppSearchImpl.getDocument(
                                VISIBILITY_PACKAGE_NAME,
                                DOCUMENT_VISIBILITY_DATABASE_NAME,
                                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                                /* id= */ prefix + "Email",
                                /* typePropertyPaths= */ Collections.emptyMap(),
                                /* callStatsBuilder= */ null),
                        /* androidVOverlayDocument= */ null);
        assertThat(actualDocument).isEqualTo(expectedDocument);
    }

    @Test
    public void testSetSchema_incompatible() throws Exception {
        List<AppSearchSchema> oldSchemas = new ArrayList<>();
        oldSchemas.add(new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("foo")
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                        .setTokenizerType(AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                        .setIndexingType(
                                AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                        .build())
                .build());
        oldSchemas.add(new AppSearchSchema.Builder("Text").build());
        // Set schema Email to AppSearch database1
        SetSchemaStats.Builder schemaStatsBuilder =
                new SetSchemaStats.Builder("package", "database1");
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        oldSchemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        schemaStatsBuilder,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats schemaStats = schemaStatsBuilder.build();
        assertThat(schemaStats.getSkippedIcingInteraction()).isFalse();

        // Create incompatible schema
        List<AppSearchSchema> newSchemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());

        // set email incompatible and delete text
        schemaStatsBuilder =
                new SetSchemaStats.Builder("package", "database1");
        internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        newSchemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ true,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        schemaStatsBuilder,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        schemaStats = schemaStatsBuilder.build();
        assertThat(schemaStats.getSkippedIcingInteraction()).isFalse();

        SetSchemaResponse setSchemaResponse = internalSetSchemaResponse.getSetSchemaResponse();
        assertThat(setSchemaResponse.getDeletedTypes()).containsExactly("Text");
        assertThat(setSchemaResponse.getIncompatibleTypes()).containsExactly("Email");
    }

    @Test
    public void testRemoveSchema() throws Exception {
        List<SchemaTypeConfigProto> existingSchemas =
                mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList();

        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("Email").build(),
                new AppSearchSchema.Builder("Document").build());
        // Set schema Email and Document to AppSearch database1
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Create expected schemaType proto.
        SchemaProto expectedProto = SchemaProto.newBuilder()
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database1/Email")
                                .setDescription("")
                                .setVersion(0))
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database1/Document")
                                .setDescription("")
                                .setVersion(0))
                .build();
        expectedProto = getSchemaProtoWithDatabase(expectedProto);

        // Check both schema Email and Document saved correctly.
        List<SchemaTypeConfigProto> expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);

        final List<AppSearchSchema> finalSchemas = Collections.singletonList(
                new AppSearchSchema.Builder("Email").build());
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                        "package",
                        "database1",
                        finalSchemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /*forceOverride=*/ false,
                        /*version=*/ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        // We are fail to set this call since forceOverride is false.
        assertThat(internalSetSchemaResponse.isSuccess()).isFalse();
        SetSchemaResponse setSchemaResponse = internalSetSchemaResponse.getSetSchemaResponse();
        // Check the incompatible reason is we are trying to delete Document type.
        assertThat(setSchemaResponse.getDeletedTypes()).containsExactly("Document");

        // ForceOverride to delete.
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                finalSchemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Check Document schema is removed.
        expectedProto = SchemaProto.newBuilder()
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database1/Email")
                                .setDescription("")
                                .setVersion(0))
                .build();
        expectedProto = getSchemaProtoWithDatabase(expectedProto);

        expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);
    }

    @Test
    public void testRemoveSchema_differentDataBase() throws Exception {
        List<SchemaTypeConfigProto> existingSchemas =
                mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList();

        // Create schemas
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("Email").build(),
                new AppSearchSchema.Builder("Document").build());

        // Set schema Email and Document to AppSearch database1 and 2
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database2",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Create expected schemaType proto.
        SchemaProto expectedProto = SchemaProto.newBuilder()
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database1/Email")
                                .setDescription("")
                                .setVersion(0))
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database1/Document")
                                .setDescription("")
                                .setVersion(0))
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database2/Email")
                                .setDescription("")
                                .setVersion(0))
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database2/Document")
                                .setDescription("")
                                .setVersion(0))
                .build();
        expectedProto = getSchemaProtoWithDatabase(expectedProto);

        // Check Email and Document is saved in database 1 and 2 correctly.
        List<SchemaTypeConfigProto> expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);

        // Save only Email to database1 this time.
        schemas = Collections.singletonList(new AppSearchSchema.Builder("Email").build());
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Create expected schemaType list, database 1 should only contain Email but database 2
        // remains in same.
        expectedProto = SchemaProto.newBuilder()
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database1/Email")
                                .setDescription("")
                                .setVersion(0))
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database2/Email")
                                .setDescription("")
                                .setVersion(0))
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database2/Document")
                                .setDescription("")
                                .setVersion(0))
                .build();
        expectedProto = getSchemaProtoWithDatabase(expectedProto);

        // Check nothing changed in database2.
        expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);
    }

    @Test
    public void testWriteAndReadBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }

        // commit the change and read the blob.
        mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);
        byte[] readBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd =  mAppSearchImpl.openReadBlob("package", "db1", handle,
                new CallerAccess("package"),
                /*callStatsBuilder=*/null);
                InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(readBytes);
        }
        assertThat(readBytes).isEqualTo(data);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testCommitEncryptedBlob_icingNotIsolated_throwsUnavailable() throws Exception {
        // AppSearchImpl creates its own Icing instance, which is not isolated.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .build(),
                        ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                        mAppSearchImpl.openWriteBlob(
                                "package",
                                "db1",
                                handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /* callStatsBuilder= */ null);
                OutputStream outputStream =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        byte[] symmetricKey = generateRandomBytes(32);
        byte[] aeadParams = new byte[] {5, 6, 7, 8};

        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.commitBlob(
                                        "package",
                                        "db1",
                                        handle,
                                        symmetricKey,
                                        aeadParams,
                                        /* ownerTag= */ null,
                                        /* callStatsBuilder= */ null));

        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);
        // The blob is still pending, so it can be committed afterwards.
        mAppSearchImpl.commitBlob(
                "package",
                "db1",
                handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /* callStatsBuilder= */ null);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testCommitEncryptedBlob_icingIsolatedWithoutPerUserStorage_throwsUnavailable()
            throws Exception {
        // The Icing instance is isolated, but it keeps the data of all users in shared storage.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment.ISOLATED))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                        mAppSearchImpl.openWriteBlob(
                                "package",
                                "db1",
                                handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /* callStatsBuilder= */ null);
                OutputStream outputStream =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        byte[] symmetricKey = generateRandomBytes(32);
        byte[] aeadParams = new byte[] {5, 6, 7, 8};

        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.commitBlob(
                                        "package",
                                        "db1",
                                        handle,
                                        symmetricKey,
                                        aeadParams,
                                        /* ownerTag= */ null,
                                        /* callStatsBuilder= */ null));

        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testCommitEncryptedBlob_vmDisabled_throwsUnavailable() throws Exception {
        // The VM is disabled for the user and the Icing instance is not isolated.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(false);
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new IcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ false)))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                        mAppSearchImpl.openWriteBlob(
                                "package",
                                "db1",
                                handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /* callStatsBuilder= */ null);
                OutputStream outputStream =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        byte[] symmetricKey = generateRandomBytes(32);
        byte[] aeadParams = new byte[] {5, 6, 7, 8};

        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.commitBlob(
                                        "package",
                                        "db1",
                                        handle,
                                        symmetricKey,
                                        aeadParams,
                                        /* ownerTag= */ null,
                                        /* callStatsBuilder= */ null));

        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testCommitEncryptedBlob_vmEnabledButIcingNotIsolated_throwsUnavailable()
            throws Exception {
        // The VM is enabled for the user, but the Icing instance in use is not isolated, e.g.
        // while data is being migrated to isolated storage. Only the Icing instance in use
        // decides whether blob keys are protected.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment
                                                        .NOT_ISOLATED))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(
                        calculateDigest(generateRandomBytes(20)), "package", "db1", "ns");

        // The check happens before the blob is read, so the blob doesn't need to be written.
        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.commitBlob(
                                        "package",
                                        "db1",
                                        handle,
                                        /* symmetricKey= */ generateRandomBytes(32),
                                        /* aeadParams= */ new byte[] {5, 6, 7, 8},
                                        /* ownerTag= */ null,
                                        /* callStatsBuilder= */ null));

        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testCommitEncryptedBlob_vmDisabledButIcingIsolatedWithPerUserStorage_succeeds()
            throws Exception {
        // The VM is disabled for the user, but the Icing instance in use is still isolated with
        // per-user storage: the data is being migrated back to the host. Only the Icing instance
        // in use decides whether blob keys are protected. Encrypted blobs are dropped when the
        // data is migrated out of isolated storage.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(false);
        String visiblePrefix = PrefixUtil.createPrefix("package", "db1");
        VisibilityChecker mockVisibilityChecker =
                createMockVisibilityChecker(ImmutableSet.of(visiblePrefix + "ns"));
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setVisibilityChecker(mockVisibilityChecker)
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment
                                                        .ISOLATED_WITH_PER_USER_STORAGE))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                        mAppSearchImpl.openWriteBlob(
                                "package",
                                "db1",
                                handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /* callStatsBuilder= */ null);
                OutputStream outputStream =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        byte[] symmetricKey = generateRandomBytes(32);
        byte[] aeadParams = new byte[] {5, 6, 7, 8};

        mAppSearchImpl.commitBlob(
                "package",
                "db1",
                handle,
                symmetricKey,
                aeadParams,
                /* ownerTag= */ null,
                /* callStatsBuilder= */ null);

        WrappedBlobEncryptionKey wrappedBlobEncryptionKey =
                mAppSearchImpl.getWrappedBlobEncryptionKey(
                        "package",
                        "db1",
                        handle,
                        new CallerAccess("package"),
                        /* trustedComponentPublicKey= */ generateRandomBytes(32),
                        /* trustedComponentAttestation= */ generateRandomBytes(16),
                        /* callStatsBuilder= */ null);
        assertThat(wrappedBlobEncryptionKey.getWrappedDek()).isEqualTo(symmetricKey);
        assertThat(wrappedBlobEncryptionKey.getAeadParams()).isEqualTo(aeadParams);
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testCommitEncryptedBlob_flagDisabled_throwsUnavailable() throws Exception {
        // Even an isolated Icing instance with per-user storage doesn't accept blob keys while
        // the flag is disabled.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment
                                                        .ISOLATED_WITH_PER_USER_STORAGE))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(
                        calculateDigest(generateRandomBytes(20)), "package", "db1", "ns");

        // The check happens before the blob is read, so the blob doesn't need to be written.
        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.commitBlob(
                                        "package",
                                        "db1",
                                        handle,
                                        /* symmetricKey= */ generateRandomBytes(32),
                                        /* aeadParams= */ new byte[] {5, 6, 7, 8},
                                        /* ownerTag= */ null,
                                        /* callStatsBuilder= */ null));

        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testCommitEncryptedBlobAndOpenReadBlob() throws Exception {
        // Encrypted blobs can only be committed by an isolated Icing instance with per-user
        // storage, so inject an Icing instance like that one and enable the VM for the user.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        String visiblePrefix = PrefixUtil.createPrefix("package", "db1");
        VisibilityChecker mockVisibilityChecker =
                createMockVisibilityChecker(ImmutableSet.of(visiblePrefix + "ns"));
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setVisibilityChecker(mockVisibilityChecker)
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment
                                                        .ISOLATED_WITH_PER_USER_STORAGE))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        // Make the blob namespace visible to other packages so that it can be read globally.
        mAppSearchImpl.setBlobNamespaceVisibility(
                "package",
                "db1",
                ImmutableList.of(new InternalVisibilityConfig.Builder("ns").build()),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* callStatsBuilder= */ null);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                        mAppSearchImpl.openWriteBlob(
                                "package",
                                "db1",
                                handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /* callStatsBuilder= */ null);
                OutputStream outputStream =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }

        byte[] symmetricKey = generateRandomBytes(32);
        byte[] aeadParams = new byte[] {5, 6, 7, 8};
        byte[] ownerTag = new byte[] {9, 10};

        mAppSearchImpl.commitBlob(
                "package",
                "db1",
                handle,
                symmetricKey,
                aeadParams,
                ownerTag,
                /* callStatsBuilder= */ null);

        byte[] readBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd =
                        mAppSearchImpl.openReadBlob(
                                "package",
                                "db1",
                                handle,
                                new CallerAccess("package"),
                                /* callStatsBuilder= */ null);
                InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(readBytes);
        }
        assertThat(readBytes).isEqualTo(data);

        byte[] globalReadBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd =
                        mAppSearchImpl.globalOpenReadBlob(
                                handle, mSelfCallerAccess, /* callStatsBuilder= */ null);
                InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(globalReadBytes);
        }
        assertThat(globalReadBytes).isEqualTo(data);

        byte[] trustedComponentPublicKey = generateRandomBytes(32);
        byte[] trustedComponentAttestation = generateRandomBytes(16);
        WrappedBlobEncryptionKey wrappedBlobEncryptionKey =
                mAppSearchImpl.getWrappedBlobEncryptionKey(
                        "package",
                        "db1",
                        handle,
                        new CallerAccess("package"),
                        trustedComponentPublicKey,
                        trustedComponentAttestation,
                        /* callStatsBuilder= */ null);
        assertThat(wrappedBlobEncryptionKey.getWrappedDek()).isEqualTo(symmetricKey);
        assertThat(wrappedBlobEncryptionKey.getAeadParams()).isEqualTo(aeadParams);

        WrappedBlobEncryptionKey globalWrappedBlobEncryptionKey =
                mAppSearchImpl.globalGetWrappedBlobEncryptionKey(
                        handle,
                        trustedComponentPublicKey,
                        trustedComponentAttestation,
                        mSelfCallerAccess,
                        /* callStatsBuilder= */ null);
        assertThat(globalWrappedBlobEncryptionKey.getWrappedDek()).isEqualTo(symmetricKey);
        assertThat(globalWrappedBlobEncryptionKey.getAeadParams()).isEqualTo(aeadParams);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testGlobalGetWrappedBlobEncryptionKey_namespaceNotVisibleToCaller_throwsNotFound()
            throws Exception {
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        // No blob namespace is visible to other packages.
        VisibilityChecker mockVisibilityChecker = createMockVisibilityChecker(ImmutableSet.of());
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setVisibilityChecker(mockVisibilityChecker)
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment
                                                        .ISOLATED_WITH_PER_USER_STORAGE))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                        mAppSearchImpl.openWriteBlob(
                                "package",
                                "db1",
                                handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /* callStatsBuilder= */ null);
                OutputStream outputStream =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        mAppSearchImpl.commitBlob(
                "package",
                "db1",
                handle,
                /* symmetricKey= */ generateRandomBytes(32),
                /* aeadParams= */ new byte[] {5, 6, 7, 8},
                /* ownerTag= */ new byte[] {9, 10},
                /* callStatsBuilder= */ null);

        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.globalGetWrappedBlobEncryptionKey(
                                        handle,
                                        /* trustedComponentPublicKey= */ generateRandomBytes(32),
                                        /* trustedComponentAttestation= */ generateRandomBytes(16),
                                        new CallerAccess("otherPackage"),
                                        /* callStatsBuilder= */ null));

        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testGetWrappedBlobEncryptionKey_blobOfOtherPackage_throwsInvalidArgument()
            throws Exception {
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .build(),
                        ALWAYS_OPTIMIZE);
        byte[] digest = calculateDigest(generateRandomBytes(10));
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");

        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.getWrappedBlobEncryptionKey(
                                        "otherPackage",
                                        "db1",
                                        handle,
                                        new CallerAccess("otherPackage"),
                                        /* trustedComponentPublicKey= */ generateRandomBytes(32),
                                        /* trustedComponentAttestation= */ generateRandomBytes(16),
                                        /* callStatsBuilder= */ null));

        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_INVALID_ARGUMENT);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testGetWrappedBlobEncryptionKey_unencryptedBlob_throwsNotFound() throws Exception {
        // Blob keys can only be wrapped by an isolated Icing instance with per-user storage, so
        // inject an Icing instance like that one and enable the VM for the user.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        String visiblePrefix = PrefixUtil.createPrefix("package", "db1");
        VisibilityChecker mockVisibilityChecker =
                createMockVisibilityChecker(ImmutableSet.of(visiblePrefix + "ns"));
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setVisibilityChecker(mockVisibilityChecker)
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment
                                                        .ISOLATED_WITH_PER_USER_STORAGE))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        // Make the blob namespace visible to other packages so that it can be read globally.
        mAppSearchImpl.setBlobNamespaceVisibility(
                "package",
                "db1",
                ImmutableList.of(new InternalVisibilityConfig.Builder("ns").build()),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* callStatsBuilder= */ null);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                        mAppSearchImpl.openWriteBlob(
                                "package",
                                "db1",
                                handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /* callStatsBuilder= */ null);
                OutputStream outputStream =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        mAppSearchImpl.commitBlob(
                "package",
                "db1",
                handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /* callStatsBuilder= */ null);

        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.getWrappedBlobEncryptionKey(
                                        "package",
                                        "db1",
                                        handle,
                                        new CallerAccess("package"),
                                        new byte[32],
                                        new byte[16],
                                        /* callStatsBuilder= */ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testGetWrappedBlobEncryptionKey_icingNotIsolated_throwsUnavailable()
            throws Exception {
        // AppSearchImpl creates its own Icing instance, which is not isolated.
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .build(),
                        ALWAYS_OPTIMIZE);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(
                        calculateDigest(generateRandomBytes(20)), "package", "db1", "ns");

        AppSearchException exception =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.getWrappedBlobEncryptionKey(
                                        "package",
                                        "db1",
                                        handle,
                                        new CallerAccess("package"),
                                        new byte[32],
                                        new byte[16],
                                        /* callStatsBuilder= */ null));
        assertThat(exception.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);

        AppSearchException globalException =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.globalGetWrappedBlobEncryptionKey(
                                        handle,
                                        new byte[32],
                                        new byte[16],
                                        mSelfCallerAccess,
                                        /* callStatsBuilder= */ null));
        assertThat(globalException.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB)
    public void testGetWrappedBlobEncryptionKey_icingWithoutPerUserStorage_throwsUnavailable()
            throws Exception {
        // The Icing instance is isolated, but it keeps the data of all users in shared storage.
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .setIcingSearchEngine(
                                        new FakeVmIcingSearchEngine(
                                                mUnlimitedConfig.toIcingSearchEngineOptions(
                                                        mAppSearchDir.getAbsolutePath(),
                                                        /* isVmEnabled= */ true),
                                                IcingSearchEngineInterface.Environment.ISOLATED))
                                .setLaunchVmFeatures(launchVmFeatures)
                                .build(),
                        ALWAYS_OPTIMIZE);
        AppSearchBlobHandle handle =
                AppSearchBlobHandle.createWithSha256(
                        calculateDigest(generateRandomBytes(20)), "package", "db1", "ns");

        AppSearchException exception =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.getWrappedBlobEncryptionKey(
                                        "package",
                                        "db1",
                                        handle,
                                        new CallerAccess("package"),
                                        new byte[32],
                                        new byte[16],
                                        /* callStatsBuilder= */ null));
        assertThat(exception.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);

        AppSearchException globalException =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.globalGetWrappedBlobEncryptionKey(
                                        handle,
                                        new byte[32],
                                        new byte[16],
                                        mSelfCallerAccess,
                                        /* callStatsBuilder= */ null));
        assertThat(globalException.getResultCode()).isEqualTo(AppSearchResult.RESULT_UNAVAILABLE);
    }

    @Test
    public void testWriteAfterCommit_notAllowed() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        // Open a pfd for write, write the blob data without close the pfd.
        ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
        try (FileOutputStream outputStream = new FileOutputStream(writePfd.getFileDescriptor())) {
            outputStream.write(data);
            outputStream.flush();
        }

        // Commit the blob.
        mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        // Keep writing to the pfd for write.
        assertThrows(IOException.class,
                () -> {
                try (FileOutputStream outputStream =
                         new FileOutputStream(writePfd.getFileDescriptor())) {
                    outputStream.write(data);
                    outputStream.flush();
                }
            });
    }

    @Test
    public void testRemovePendingBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                    OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }

        mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        // Remove the committed blob
        mAppSearchImpl.removeBlob("package", "db1", handle,
                /*callStatsBuilder=*/null);

        // Read will get NOT_FOUND
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.openReadBlob("package", "db1", handle,
                        new CallerAccess("package"),
                        /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_NOT_FOUND);
        assertThat(e.getMessage()).contains("Cannot find the blob for handle");
    }

    @Test
    public void testRemoveCommittedBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }

        // Remove the blob
        mAppSearchImpl.removeBlob("package", "db1", handle,
                /*callStatsBuilder=*/null);

        // Commit will get NOT_FOUND
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_NOT_FOUND);
        assertThat(e.getMessage()).contains("Cannot find the blob for handle");
    }

    @Test
    public void testRemoveAndReWriteBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] wrongData = generateRandomBytes(10 * 1024); // 10 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                    OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            // write wrong data
            outputStream.write(wrongData);
            outputStream.flush();
        }

        // Remove the blob
        mAppSearchImpl.removeBlob("package", "db1", handle,
                /*callStatsBuilder=*/null);

        // reopen and rewrite
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }

        // commit the change and read the blob.
        mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);
        byte[] readBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd =  mAppSearchImpl.openReadBlob("package", "db1", handle,
                new CallerAccess("package"),
                /*callStatsBuilder=*/null);
                InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(readBytes);
        }
        assertThat(readBytes).isEqualTo(data);
    }

    @Test
    public void testOpenReadForWrite_notAllowed() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20); // 20 Bytes
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                    OutputStream outputStream = new ParcelFileDescriptor
                            .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }

        // commit the change and read the blob.
        mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        // Open output stream on read-only pfd.
        assertThrows(IOException.class, () -> {
            try (ParcelFileDescriptor readPfd =
                         mAppSearchImpl.openReadBlob("package", "db1", handle,
                                 new CallerAccess("package"),
                                 /*callStatsBuilder=*/null);
                    OutputStream outputStream = new ParcelFileDescriptor
                            .AutoCloseOutputStream(readPfd)) {
                outputStream.write(data);
            }
        });
    }

    @Test
    public void testOpenWriteForRead_allowed() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20); // 20 Bytes
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        // openWriteBlob returns read and write fd.
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                InputStream inputStream = new ParcelFileDescriptor
                        .AutoCloseInputStream(writePfd)) {
            inputStream.read(new byte[10]);
        }
    }

    @Test
    public void testOpenMultipleBlobForWrite() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20); // 20 Bytes
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");

        // only allow open 1 fd for writing.
        try (ParcelFileDescriptor writePfd1 =
                     mAppSearchImpl.openWriteBlob("package", "db1", handle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null);
                ParcelFileDescriptor writePfd2 =
                        mAppSearchImpl.openWriteBlob("package", "db1", handle,
                                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                                /*callStatsBuilder=*/null)) {
            assertThat(writePfd1).isEqualTo(writePfd2);
        }
    }

    @Test
    public void testOpenMultipleBlobForRead() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20); // 20 Bytes
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");

        // write a blob first.
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob("package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        // commit the change and read the blob.
        mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        // allow open multiple fd for reading.
        try (ParcelFileDescriptor readPfd1 =
                     mAppSearchImpl.openReadBlob("package", "db1", handle,
                             new CallerAccess("package"),
                             /*callStatsBuilder=*/null);
                ParcelFileDescriptor readPfd2 =
                        mAppSearchImpl.openReadBlob("package", "db1", handle,
                                new CallerAccess("package"),
                                /*callStatsBuilder=*/null)) {
            assertThat(readPfd1).isNotEqualTo(readPfd2);
        }
    }

    @Test
    public void testRevokeFileDescriptor() throws Exception {
        mAppSearchImpl.close();
        // Initialize AppSearch with revocable file descriptor store.
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd =
                     mAppSearchImpl.openWriteBlob("package", "db1", handle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null)) {
            // Clear package data and all file descriptor to that package will be revoked.
            mAppSearchImpl.clearPackageData("package");

            assertThrows(IOException.class, () -> {
                try (OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
                    outputStream.write(data);
                }
            });
        }

        // reopen file descriptor could work.
        try (ParcelFileDescriptor writePfd2 =
                     mAppSearchImpl.openWriteBlob("package", "db1", handle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null)) {
            try (FileOutputStream outputStream =
                         new FileOutputStream(writePfd2.getFileDescriptor())) {
                outputStream.write(data);
            }
            // close the AppSearchImpl will revoke all sent fds.
            mAppSearchImpl.close();
            assertThrows(IOException.class, () -> {
                try (FileOutputStream outputStream =
                             new FileOutputStream(writePfd2.getFileDescriptor())) {
                    outputStream.write(data);
                }
            });
        }
    }

    @Test
    public void testInvalidBlobHandle() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");

        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.openWriteBlob("wrongPackageName", "db1", handle,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_INVALID_ARGUMENT);
        assertThat(e.getMessage()).contains("Blob package doesn't match calling package, "
                + "calling package: wrongPackageName, blob package: package");

        e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.openWriteBlob("package", "wrongDb", handle,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_INVALID_ARGUMENT);
        assertThat(e.getMessage()).contains("Blob database doesn't match calling database, "
                + "calling database: wrongDb, blob database: db1");
    }

    @Test
    public void testSetBlobVisibility() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);

        SchemaVisibilityConfig visibleToConfig = new SchemaVisibilityConfig.Builder()
                .addAllowedPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .addRequiredPermissions(ImmutableSet.of(1, 2))
                .setPubliclyVisibleTargetPackage(new PackageIdentifier("pkgFoo", new byte[32]))
                .build();
        InternalVisibilityConfig config = new InternalVisibilityConfig.Builder("namespace")
                .setNotDisplayedBySystem(false)
                .addVisibleToConfig(visibleToConfig)
                .build();

        String prefix = PrefixUtil.createPrefix("package", "db1");
        mAppSearchImpl.setBlobNamespaceVisibility("package", "db1", ImmutableList.of(config),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);

        // Expect the config will be added prefix.
        InternalVisibilityConfig expectedConfig =
                new InternalVisibilityConfig.Builder(prefix + "namespace")
                        .setNotDisplayedBySystem(false)
                        .addVisibleToConfig(visibleToConfig)
                        .build();
        assertThat(mAppSearchImpl.mBlobVisibilityStoreLocked
                .getVisibility(prefix + "namespace"))
                .isEqualTo(expectedConfig);

        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        GenericDocument visibilityDocument = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                /*id=*/ prefix + "namespace",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        GenericDocument overLayVisibilityDocument = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_ANDROID_V_OVERLAY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                /*id=*/ prefix + "namespace",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);

        InternalVisibilityConfig outputConfig = VisibilityToDocumentConverter
                .createInternalVisibilityConfig(visibilityDocument, overLayVisibilityDocument);

        assertThat(outputConfig).isEqualTo(expectedConfig);
    }

    @Test
    public void testRemoveBlobVisibility() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);

        SchemaVisibilityConfig visibleToConfig1 = new SchemaVisibilityConfig.Builder()
                .addAllowedPackage(new PackageIdentifier("pkgBar1", new byte[32]))
                .addRequiredPermissions(ImmutableSet.of(1, 2))
                .setPubliclyVisibleTargetPackage(new PackageIdentifier("pkgFoo1", new byte[32]))
                .build();
        InternalVisibilityConfig config1 = new InternalVisibilityConfig.Builder("namespace1")
                .setNotDisplayedBySystem(false)
                .addVisibleToConfig(visibleToConfig1)
                .build();
        SchemaVisibilityConfig visibleToConfig2 = new SchemaVisibilityConfig.Builder()
                .addAllowedPackage(new PackageIdentifier("pkgBar2", new byte[32]))
                .addRequiredPermissions(ImmutableSet.of(3, 4))
                .setPubliclyVisibleTargetPackage(new PackageIdentifier("pkgFoo2", new byte[32]))
                .build();
        InternalVisibilityConfig config2 = new InternalVisibilityConfig.Builder("namespace2")
                .setNotDisplayedBySystem(false)
                .addVisibleToConfig(visibleToConfig2)
                .build();

        String prefix = PrefixUtil.createPrefix("package", "db1");
        mAppSearchImpl.setBlobNamespaceVisibility("package", "db1",
                ImmutableList.of(config1, config2),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);

        // Expect the config will be added prefix.
        InternalVisibilityConfig expectedConfig1 =
                new InternalVisibilityConfig.Builder(prefix + "namespace1")
                        .setNotDisplayedBySystem(false)
                        .addVisibleToConfig(visibleToConfig1)
                        .build();
        assertThat(mAppSearchImpl.mBlobVisibilityStoreLocked
                .getVisibility(prefix + "namespace1"))
                .isEqualTo(expectedConfig1);

        InternalVisibilityConfig expectedConfig2 =
                new InternalVisibilityConfig.Builder(prefix + "namespace2")
                        .setNotDisplayedBySystem(false)
                        .addVisibleToConfig(visibleToConfig2)
                        .build();
        assertThat(mAppSearchImpl.mBlobVisibilityStoreLocked
                .getVisibility(prefix + "namespace2"))
                .isEqualTo(expectedConfig2);

        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        GenericDocument visibilityDocument1 = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                /*id=*/ prefix + "namespace1",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        GenericDocument overLayVisibilityDocument1 = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_ANDROID_V_OVERLAY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                /*id=*/ prefix + "namespace1",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        InternalVisibilityConfig outputConfig1 = VisibilityToDocumentConverter
                .createInternalVisibilityConfig(visibilityDocument1, overLayVisibilityDocument1);
        assertThat(outputConfig1).isEqualTo(expectedConfig1);

        GenericDocument visibilityDocument2 = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                /*id=*/ prefix + "namespace2",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        GenericDocument overLayVisibilityDocument2 = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_ANDROID_V_OVERLAY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                /*id=*/ prefix + "namespace2",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        InternalVisibilityConfig outputConfig2 = VisibilityToDocumentConverter
                .createInternalVisibilityConfig(visibilityDocument2, overLayVisibilityDocument2);
        assertThat(outputConfig2).isEqualTo(expectedConfig2);

        // remove config1 by only set config2 to db
        mAppSearchImpl.setBlobNamespaceVisibility("package", "db1",
                /*visibilityConfigs=*/ImmutableList.of(config2),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);

        // Check config 1 is removed from VisibilityStore
        assertThat(mAppSearchImpl.mBlobVisibilityStoreLocked
                .getVisibility(prefix + "namespace1")).isNull();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.getDocument(
                        VISIBILITY_PACKAGE_NAME,
                        BLOB_VISIBILITY_DATABASE_NAME,
                        VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                        /*id=*/ prefix + "namespace1",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo(
                "Document (VS#Pkg$VSBlob#Db/, package$db1/namespace1) not found.");
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.getDocument(
                        VISIBILITY_PACKAGE_NAME,
                        BLOB_ANDROID_V_OVERLAY_DATABASE_NAME,
                        VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                        /*id=*/ prefix + "namespace1",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo(
                "Document (VS#Pkg$VSBlob#AndroidVDb/androidVOverlay, "
                        + "package$db1/namespace1) not found.");

        // Config2 remains.
        assertThat(mAppSearchImpl.mBlobVisibilityStoreLocked
                .getVisibility(prefix + "namespace2"))
                .isEqualTo(expectedConfig2);
        visibilityDocument2 = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                /*id=*/ prefix + "namespace2",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        overLayVisibilityDocument2 = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                BLOB_ANDROID_V_OVERLAY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                /*id=*/ prefix + "namespace2",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        outputConfig2 = VisibilityToDocumentConverter
                .createInternalVisibilityConfig(visibilityDocument2, overLayVisibilityDocument2);

        assertThat(outputConfig2).isEqualTo(expectedConfig2);
    }

    @Test
    public void testGlobalReadBlob() throws Exception {
        String visiblePrefix = PrefixUtil.createPrefix("package", "db1");
        VisibilityChecker mockVisibilityChecker =
                createMockVisibilityChecker(ImmutableSet.of(visiblePrefix + "visibleNamespace"));
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker)
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);

        // Set mock visibility setting.
        InternalVisibilityConfig config =
                new InternalVisibilityConfig.Builder("visibleNamespace").build();
        mAppSearchImpl.setBlobNamespaceVisibility(
                "package", "db1", ImmutableList.of(config),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);

        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle visibleHandle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "visibleNamespace");
        try (ParcelFileDescriptor writePfd =
                     mAppSearchImpl.openWriteBlob("package", "db1", visibleHandle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                         .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        mAppSearchImpl.commitBlob("package", "db1", visibleHandle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        AppSearchBlobHandle nonVisibleHandle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "nonVisibleNamespace");
        try (ParcelFileDescriptor writePfd =
                     mAppSearchImpl.openWriteBlob("package", "db1", nonVisibleHandle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        mAppSearchImpl.commitBlob("package", "db1", nonVisibleHandle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        // visibleHandle is visible to the caller.
        byte[] readBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd =
                     mAppSearchImpl.globalOpenReadBlob(visibleHandle, mSelfCallerAccess,
                             /*callStatsBuilder=*/null);
                 InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(readBytes);
        }
        assertThat(readBytes).isEqualTo(data);

        // nonVisibleHandle is not visible to the caller.
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.globalOpenReadBlob(nonVisibleHandle, mSelfCallerAccess,
                        /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
        assertThat(e.getMessage()).contains("Cannot find the blob for handle");
    }

    @Test
    public void testGlobalReadBlob_sameErrorMessage() throws Exception {
        String visiblePrefix = PrefixUtil.createPrefix("package", "db1");
        VisibilityChecker mockVisibilityChecker =
                createMockVisibilityChecker(ImmutableSet.of(visiblePrefix + "visibleNamespace"));
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker)
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);

        // Set mock visibility setting.
        InternalVisibilityConfig config =
                new InternalVisibilityConfig.Builder("visibleNamespace").build();
        mAppSearchImpl.setBlobNamespaceVisibility(
                "package", "db1", ImmutableList.of(config),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);

        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle visibleHandle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "visibleNamespace");
        try (ParcelFileDescriptor writePfd =
                     mAppSearchImpl.openWriteBlob("package", "db1", visibleHandle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        mAppSearchImpl.commitBlob("package", "db1", visibleHandle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        AppSearchBlobHandle nonVisibleHandle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "nonVisibleNamespace");
        try (ParcelFileDescriptor writePfd =
                     mAppSearchImpl.openWriteBlob("package", "db1", nonVisibleHandle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null);
                 OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        mAppSearchImpl.commitBlob("package", "db1", nonVisibleHandle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        // visibleHandle is visible to the caller.
        byte[] readBytes = new byte[20 * 1024];
        try (ParcelFileDescriptor readPfd =
                     mAppSearchImpl.globalOpenReadBlob(visibleHandle, mSelfCallerAccess,
                             /*callStatsBuilder=*/null);
                InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            inputStream.read(readBytes);
        }
        assertThat(readBytes).isEqualTo(data);

        // nonVisibleHandle is not visible to the caller.
        AppSearchException exception1 = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.globalOpenReadBlob(nonVisibleHandle, mSelfCallerAccess,
                        /*callStatsBuilder=*/null));
        assertThat(exception1.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
        assertThat(exception1.getMessage()).contains("Cannot find the blob for handle:");
        assertThat(exception1.getCause()).isNull();

        // Remove visibleHandle and verify the error code and message should be same between not
        // found and inaccessible.
        mAppSearchImpl.removeBlob("package", "db1", visibleHandle,
                /*callStatsBuilder=*/null);
        AppSearchException exception2 = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.globalOpenReadBlob(visibleHandle, mSelfCallerAccess,
                        /*callStatsBuilder=*/null));
        assertThat(exception2.getCause()).isNull();
        assertThat(exception2.getResultCode()).isEqualTo(exception1.getResultCode());
        assertThat(exception2.getMessage()).isEqualTo(exception1.getMessage());
    }

    @Test
    public void testClearPackageData() throws Exception {
        List<SchemaTypeConfigProto> existingSchemas =
                mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList();
        Map<String, Set<String>> existingDatabases = mAppSearchImpl.getPackageToDatabases();

        // Insert package schema
        List<AppSearchSchema> schema =
                ImmutableList.of(new AppSearchSchema.Builder("schema").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schema,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert package document
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id",
                "schema").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Verify the document is indexed.
        SearchSpec searchSpec =
                new SearchSpec.Builder().setTermMatch(TermMatchType.Code.PREFIX_VALUE).build();
        SearchResultPage searchResultPage = mAppSearchImpl.query("package",
                "database",  /*queryExpression=*/ "", searchSpec, /*callerAccess=*/ null,
                /*logger=*/ null, /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).hasSize(1);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument()).isEqualTo(document);

        // Remove the package
        mAppSearchImpl.clearPackageData("package");

        // Verify the document is cleared.
        searchResultPage = mAppSearchImpl.query("package2", "database2",
                /*queryExpression=*/ "", searchSpec, /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(searchResultPage.getResults()).isEmpty();

        // Verify the schema is cleared.
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(existingSchemas);
        assertThat(mAppSearchImpl.getPackageToDatabases())
                .containsExactlyEntriesIn(existingDatabases);
    }

    @Test
    public void testPrunePackageData() throws AppSearchException {
        List<SchemaTypeConfigProto> existingSchemas =
                mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList();
        Map<String, Set<String>> existingDatabases = mAppSearchImpl.getPackageToDatabases();

        Set<String> existingPackages = new ArraySet<>(existingSchemas.size());
        for (int i = 0; i < existingSchemas.size(); i++) {
            existingPackages.add(PrefixUtil.getPackageName(existingSchemas.get(i).getSchemaType()));
        }

        // Create VisibilityConfig
        InternalVisibilityConfig visibilityConfig = new InternalVisibilityConfig.Builder("schema")
                .setNotDisplayedBySystem(true)
                .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .build();

        // Insert schema for package A and B.
        List<AppSearchSchema> schema =
                ImmutableList.of(new AppSearchSchema.Builder("schema").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "packageA",
                "database",
                schema,
                /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "packageB",
                "database",
                schema,
                /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Verify these two packages are stored in AppSearch.
        SchemaProto expectedProto = SchemaProto.newBuilder()
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("packageA$database/schema")
                                .setDescription("")
                                .setVersion(0))
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("packageB$database/schema")
                                .setDescription("")
                                .setVersion(0))
                .build();
        expectedProto = getSchemaProtoWithDatabase(expectedProto);

        List<SchemaTypeConfigProto> expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);

        // Verify these two visibility documents are stored in AppSearch.
        InternalVisibilityConfig expectedVisibilityConfigA =
                new InternalVisibilityConfig.Builder("packageA$database/schema")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        InternalVisibilityConfig expectedVisibilityConfigB =
                new InternalVisibilityConfig.Builder("packageB$database/schema")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("packageA$database/schema"))
                .isEqualTo(expectedVisibilityConfigA);
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("packageB$database/schema"))
                .isEqualTo(expectedVisibilityConfigB);

        // Prune packages
        mAppSearchImpl.prunePackageData(existingPackages);

        // Verify the schema is same as beginning.
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(existingSchemas);
        assertThat(mAppSearchImpl.getPackageToDatabases())
                .containsExactlyEntriesIn(existingDatabases);

        // Verify the VisibilitySetting is removed.
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("packageA$database/schema")).isNull();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("packageB$database/schema")).isNull();
    }

    @Test
    public void testPrunePackageData_overDatabaseScopedThreshold() throws AppSearchException {
        List<SchemaTypeConfigProto> existingSchemas =
                mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList();
        Map<String, Set<String>> existingDatabases = mAppSearchImpl.getPackageToDatabases();

        Set<String> existingPackages = new ArraySet<>(existingSchemas.size());
        for (int i = 0; i < existingSchemas.size(); i++) {
            existingPackages.add(PrefixUtil.getPackageName(existingSchemas.get(i).getSchemaType()));
        }

        // Create VisibilityConfig
        InternalVisibilityConfig visibilityConfig = new InternalVisibilityConfig.Builder("schema")
                .setNotDisplayedBySystem(true)
                .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .build();

        // Insert schema for package A and B.
        List<AppSearchSchema> schema =
                ImmutableList.of(new AppSearchSchema.Builder("schema").build());
        SchemaProto.Builder expectedProtoBuilder = SchemaProto.newBuilder();
        for (int i = 0; i < AppSearchImpl.PRUNE_PACKAGE_USING_FULL_SET_SCHEMA_THRESHOLD;
                i++) {
            String packageName = "package" + i;
            String databaseName = "database";
            InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                    packageName,
                    databaseName,
                    schema,
                    /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig),
                    /*accountPropertyPaths=*/ ImmutableMap.of(),
                    /*forceOverride=*/ false,
                    /*version=*/ 0,
                    /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                    /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
            assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

            String schemaType = PrefixUtil.createPrefix(packageName, databaseName) + "schema";
            expectedProtoBuilder.addTypes(
                    SchemaTypeConfigProto.newBuilder()
                            .setSchemaType(schemaType)
                            .setDescription("")
                            .setVersion(0));
        }

        // Verify these two packages are stored in AppSearch.
        SchemaProto expectedProto = expectedProtoBuilder.build();
        expectedProto = getSchemaProtoWithDatabase(expectedProto);

        List<SchemaTypeConfigProto> expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);

        // Verify some visibility documents
        InternalVisibilityConfig expectedVisibilityConfig1 =
                new InternalVisibilityConfig.Builder("package1$database/schema")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        InternalVisibilityConfig expectedVisibilityConfig2 =
                new InternalVisibilityConfig.Builder("package2$database/schema")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("package1$database/schema"))
                .isEqualTo(expectedVisibilityConfig1);
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("package2$database/schema"))
                .isEqualTo(expectedVisibilityConfig2);

        // Prune packages
        mAppSearchImpl.prunePackageData(existingPackages);

        // Verify the schema is same as beginning.
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(existingSchemas);
        assertThat(mAppSearchImpl.getPackageToDatabases())
                .containsExactlyEntriesIn(existingDatabases);

        // Verify the VisibilitySetting is removed.
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("package1$database/schema")).isNull();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility("package2$database/schema")).isNull();
    }

    @Test
    public void testGetPackageToDatabases() throws Exception {
        Map<String, Set<String>> existingMapping = mAppSearchImpl.getPackageToDatabases();
        Map<String, Set<String>> expectedMapping = new ArrayMap<>();
        expectedMapping.putAll(existingMapping);

        // Has database1
        expectedMapping.put("package1", ImmutableSet.of("database1"));
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1", "database1",
                Collections.singletonList(new AppSearchSchema.Builder("schema").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(mAppSearchImpl.getPackageToDatabases()).containsExactlyEntriesIn(
                expectedMapping);

        // Has both databases
        expectedMapping.put("package1", ImmutableSet.of("database1", "database2"));
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1", "database2",
                Collections.singletonList(new AppSearchSchema.Builder("schema").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(mAppSearchImpl.getPackageToDatabases()).containsExactlyEntriesIn(
                expectedMapping);

        // Has both packages
        expectedMapping.put("package2", ImmutableSet.of("database1"));
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2", "database1",
                Collections.singletonList(new AppSearchSchema.Builder("schema").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(mAppSearchImpl.getPackageToDatabases()).containsExactlyEntriesIn(
                expectedMapping);
    }

    @Test
    public void testGetAllPrefixedSchemaTypes_enableBlobStore() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        // Insert schema
        List<AppSearchSchema> schemas1 =
                Collections.singletonList(new AppSearchSchema.Builder("type1").build());
        List<AppSearchSchema> schemas2 =
                Collections.singletonList(new AppSearchSchema.Builder("type2").build());
        List<AppSearchSchema> schemas3 =
                Collections.singletonList(new AppSearchSchema.Builder("type3").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schemas1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database2",
                schemas2,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database1",
                schemas3,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(mAppSearchImpl.getAllPrefixedSchemaTypes()).containsExactly(
                "package1$database1/type1",
                "package1$database2/type2",
                "package2$database1/type3",
                "VS#Pkg$VS#Db/VisibilityType",  // plus the stored Visibility schema
                "VS#Pkg$VS#Db/VisibilityPermissionType",
                "VS#Pkg$VS#AndroidVDb/AndroidVOverlayType",
                "VS#Pkg$VSBlob#Db/VisibilityType",
                "VS#Pkg$VSBlob#Db/VisibilityPermissionType",
                "VS#Pkg$VSBlob#AndroidVDb/AndroidVOverlayType");
    }

    @FlakyTest(bugId = 204186664)
    @Test
    public void testReportUsage() throws Exception {
        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two docs
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace", "id1", "type").build();
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Report some usages. id1 has 2 app and 1 system usage, id2 has 1 app and 2 system usage.
        mAppSearchImpl.reportUsage("package", "database", "namespace",
                "id1", /*usageTimestampMillis=*/ 10, /*systemUsage=*/ false,
                /*callStatsBuilder=*/null);
        mAppSearchImpl.reportUsage("package", "database", "namespace",
                "id1", /*usageTimestampMillis=*/ 20, /*systemUsage=*/ false,
                /*callStatsBuilder=*/null);
        mAppSearchImpl.reportUsage("package", "database", "namespace",
                "id1", /*usageTimestampMillis=*/ 1000, /*systemUsage=*/ true,
                /*callStatsBuilder=*/null);

        mAppSearchImpl.reportUsage("package", "database", "namespace",
                "id2", /*usageTimestampMillis=*/ 100, /*systemUsage=*/ false,
                /*callStatsBuilder=*/null);
        mAppSearchImpl.reportUsage("package", "database", "namespace",
                "id2", /*usageTimestampMillis=*/ 200, /*systemUsage=*/ true,
                /*callStatsBuilder=*/null);
        mAppSearchImpl.reportUsage("package", "database", "namespace",
                "id2", /*usageTimestampMillis=*/ 150, /*systemUsage=*/ true,
                /*callStatsBuilder=*/null);

        // Sort by app usage count: id1 should win
        List<SearchResult> page = mAppSearchImpl.query("package", "database", "",
                new SearchSpec.Builder()
                        .setTermMatch(SearchSpec.TERM_MATCH_EXACT_ONLY)
                        .setRankingStrategy(SearchSpec.RANKING_STRATEGY_USAGE_COUNT)
                        .build(), /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null).getResults();
        assertThat(page).hasSize(2);
        assertThat(page.get(0).getGenericDocument().getId()).isEqualTo("id1");
        assertThat(page.get(1).getGenericDocument().getId()).isEqualTo("id2");

        // Sort by app usage timestamp: id2 should win
        page = mAppSearchImpl.query("package", "database", "",
                new SearchSpec.Builder()
                        .setTermMatch(SearchSpec.TERM_MATCH_EXACT_ONLY)
                        .setRankingStrategy(SearchSpec.RANKING_STRATEGY_USAGE_LAST_USED_TIMESTAMP)
                        .build(), /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null).getResults();
        assertThat(page).hasSize(2);
        assertThat(page.get(0).getGenericDocument().getId()).isEqualTo("id2");
        assertThat(page.get(1).getGenericDocument().getId()).isEqualTo("id1");

        // Sort by system usage count: id2 should win
        page = mAppSearchImpl.query("package", "database", "",
                new SearchSpec.Builder()
                        .setTermMatch(SearchSpec.TERM_MATCH_EXACT_ONLY)
                        .setRankingStrategy(SearchSpec.RANKING_STRATEGY_SYSTEM_USAGE_COUNT)
                        .build(), /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null).getResults();
        assertThat(page).hasSize(2);
        assertThat(page.get(0).getGenericDocument().getId()).isEqualTo("id2");
        assertThat(page.get(1).getGenericDocument().getId()).isEqualTo("id1");

        // Sort by system usage timestamp: id1 should win
        page = mAppSearchImpl.query("package", "database", "",
                new SearchSpec.Builder()
                        .setTermMatch(SearchSpec.TERM_MATCH_EXACT_ONLY)
                        .setRankingStrategy(
                                SearchSpec.RANKING_STRATEGY_SYSTEM_USAGE_LAST_USED_TIMESTAMP)
                        .build(), /*callerAccess=*/ null, /*logger=*/ null,
                /*callStatsBuilder=*/ null).getResults();
        assertThat(page).hasSize(2);
        assertThat(page.get(0).getGenericDocument().getId()).isEqualTo("id1");
        assertThat(page.get(1).getGenericDocument().getId()).isEqualTo("id2");
    }

    @Test
    public void testGetStorageInfoForPackages_nonexistentPackage() throws Exception {
        // "package2" doesn't exist yet, so it shouldn't have any storage size
        StorageInfo storageInfo =
                mAppSearchImpl.getStorageInfoForPackages(
                        new ArraySet<>(Collections.singleton("nonexistent.package")),
                        /*callStatsBuilder=*/null);
        assertThat(storageInfo.getSizeBytes()).isEqualTo(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(0);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(0);
    }

    @Test
    public void testGetStorageInfoForPackages_withoutDocument() throws Exception {
        // Insert schema for "package1"
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Since "package1" doesn't have a document, it get any space attributed to it.
        StorageInfo storageInfo =
                mAppSearchImpl.getStorageInfoForPackages(
                        new ArraySet<>(Collections.singleton("package1")),
                        /*callStatsBuilder=*/null);
        assertThat(storageInfo.getSizeBytes()).isEqualTo(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(0);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(0);
    }

    @Test
    public void testGetStorageInfoForPackages_proportionalToDocuments() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());

        // Insert schema for "package1"
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert document for "package1"
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Insert schema for "package2"
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert two documents for "package2"
        document = new GenericDocument.Builder<>("namespace", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package2",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        document = new GenericDocument.Builder<>("namespace", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package2",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        StorageInfo storageInfo =
                mAppSearchImpl.getStorageInfoForPackages(
                        new ArraySet<>(Collections.singleton("package1")),
                        /*callStatsBuilder=*/null);
        long size1 = storageInfo.getSizeBytes();
        assertThat(size1).isGreaterThan(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(1);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(1);

        storageInfo =
                mAppSearchImpl.getStorageInfoForPackages(
                        new ArraySet<>(Collections.singleton("package2")),
                        /*callStatsBuilder=*/null);
        long size2 = storageInfo.getSizeBytes();
        assertThat(size2).isGreaterThan(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(2);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(1);

        // Size is proportional to number of documents. Since "package2" has twice as many
        // documents as "package1", its size is twice as much too.
        assertThat(size2).isAtLeast(2 * size1);
    }

    @Test
    public void testGetStorageInfoForDatabase_nonexistentPackage() throws Exception {
        // "package2" doesn't exist yet, so it shouldn't have any storage size
        StorageInfo storageInfo = mAppSearchImpl.getStorageInfoForDatabase("nonexistent.package",
                "nonexistentDatabase",
                /*callStatsBuilder=*/null);
        assertThat(storageInfo.getSizeBytes()).isEqualTo(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(0);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(0);
    }

    @Test
    public void testGetStorageInfoForDatabase_nonexistentDatabase() throws Exception {
        // Insert schema for "package1"
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // "package2" doesn't exist yet, so it shouldn't have any storage size
        StorageInfo storageInfo = mAppSearchImpl.getStorageInfoForDatabase("package1",
                "nonexistentDatabase",
                /*callStatsBuilder=*/null);
        assertThat(storageInfo.getSizeBytes()).isEqualTo(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(0);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(0);
    }

    @Test
    public void testGetStorageInfoForDatabase_withoutDocument() throws Exception {
        // Insert schema for "package1"
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Since "package1", "database1" doesn't have a document, it get any space attributed to it.
        StorageInfo storageInfo = mAppSearchImpl.getStorageInfoForDatabase("package1", "database1",
                /*callStatsBuilder=*/null);
        assertThat(storageInfo.getSizeBytes()).isEqualTo(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(0);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(0);
    }

    @Test
    public void testGetStorageInfoForDatabase_proportionalToDocuments() throws Exception {
        // Insert schema for "package1", "database1" and "database2"
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database2",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a document for "package1", "database1"
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Add two documents for "package1", "database2"
        document = new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database2",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        document = new GenericDocument.Builder<>("namespace1", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package1",
                "database2",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        StorageInfo storageInfo = mAppSearchImpl.getStorageInfoForDatabase("package1", "database1",
                /*callStatsBuilder=*/null);
        long size1 = storageInfo.getSizeBytes();
        assertThat(size1).isGreaterThan(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(1);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(1);

        storageInfo = mAppSearchImpl.getStorageInfoForDatabase("package1", "database2",
                /*callStatsBuilder=*/null);
        long size2 = storageInfo.getSizeBytes();
        assertThat(size2).isGreaterThan(0);
        assertThat(storageInfo.getAliveDocumentsCount()).isEqualTo(2);
        assertThat(storageInfo.getAliveNamespacesCount()).isEqualTo(1);

        // Size is proportional to number of documents. Since "database2" has twice as many
        // documents as "database1", its size is twice as much too.
        assertThat(size2).isAtLeast(2 * size1);
    }

    @Test
    public void testGetStorageInfoForPackages_withBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);

        byte[] data1 = generateRandomBytes(5 * 1024); // 5 KiB
        byte[] digest1 = calculateDigest(data1);
        AppSearchBlobHandle handle1 = AppSearchBlobHandle.createWithSha256(
                digest1, "package1", "db1", "ns");
        ParcelFileDescriptor writePfd1 = mAppSearchImpl.openWriteBlob("package1", "db1", handle1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
        try (OutputStream outputStream = new ParcelFileDescriptor
                .AutoCloseOutputStream(writePfd1)) {
            outputStream.write(data1);
            outputStream.flush();
        }

        byte[] data2 = generateRandomBytes(10 * 1024); // 10 KiB
        byte[] digest2 = calculateDigest(data2);
        AppSearchBlobHandle handle2 = AppSearchBlobHandle.createWithSha256(
                digest2, "package1", "db1", "ns");
        ParcelFileDescriptor writePfd2 = mAppSearchImpl.openWriteBlob("package1", "db1", handle2,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
        try (OutputStream outputStream = new ParcelFileDescriptor
                .AutoCloseOutputStream(writePfd2)) {
            outputStream.write(data2);
            outputStream.flush();
        }

        byte[] data3 = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest3 = calculateDigest(data3);
        AppSearchBlobHandle handle3 = AppSearchBlobHandle.createWithSha256(
                digest3, "package2", "db1", "ns");
        ParcelFileDescriptor writePfd3 = mAppSearchImpl.openWriteBlob("package2", "db1", handle3,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
        try (OutputStream outputStream = new ParcelFileDescriptor
                .AutoCloseOutputStream(writePfd3)) {
            outputStream.write(data3);
            outputStream.flush();
        }

        StorageInfo storageInfo1 =
                mAppSearchImpl.getStorageInfoForPackages(
                        new ArraySet<>(Collections.singleton("package1")),
                        /*callStatsBuilder=*/null);
        assertThat(storageInfo1.getBlobsSizeBytes()).isEqualTo(15 * 1024);
        assertThat(storageInfo1.getBlobsCount()).isEqualTo(2);
        StorageInfo storageInfo2 =
                mAppSearchImpl.getStorageInfoForPackages(
                        new ArraySet<>(Collections.singleton("package2")),
                        /*callStatsBuilder=*/null);
        assertThat(storageInfo2.getBlobsSizeBytes()).isEqualTo(20 * 1024);
        assertThat(storageInfo2.getBlobsCount()).isEqualTo(1);
    }

    @Test
    public void testGetStorageInfoForDatabase_withBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data1 = generateRandomBytes(5 * 1024); // 5 KiB
        byte[] digest1 = calculateDigest(data1);
        AppSearchBlobHandle handle1 = AppSearchBlobHandle.createWithSha256(
                digest1, "package", "db1", "ns");
        ParcelFileDescriptor writePfd1 = mAppSearchImpl.openWriteBlob("package", "db1", handle1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
        try (OutputStream outputStream = new ParcelFileDescriptor
                .AutoCloseOutputStream(writePfd1)) {
            outputStream.write(data1);
            outputStream.flush();
        }

        byte[] data2 = generateRandomBytes(10 * 1024); // 10 KiB
        byte[] digest2 = calculateDigest(data2);
        AppSearchBlobHandle handle2 = AppSearchBlobHandle.createWithSha256(
                digest2, "package", "db1", "ns");
        ParcelFileDescriptor writePfd2 = mAppSearchImpl.openWriteBlob("package", "db1", handle2,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
        try (OutputStream outputStream = new ParcelFileDescriptor
                .AutoCloseOutputStream(writePfd2)) {
            outputStream.write(data2);
            outputStream.flush();
        }

        byte[] data3 = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest3 = calculateDigest(data3);
        AppSearchBlobHandle handle3 = AppSearchBlobHandle.createWithSha256(
                digest3, "package", "db2", "ns");
        ParcelFileDescriptor writePfd3 = mAppSearchImpl.openWriteBlob("package", "db2", handle3,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
        try (OutputStream outputStream = new ParcelFileDescriptor
                .AutoCloseOutputStream(writePfd3)) {
            outputStream.write(data3);
            outputStream.flush();
        }

        StorageInfo storageInfo1 = mAppSearchImpl.getStorageInfoForDatabase("package", "db1",
                /*callStatsBuilder=*/null);
        assertThat(storageInfo1.getBlobsSizeBytes()).isEqualTo(15 * 1024);
        assertThat(storageInfo1.getBlobsCount()).isEqualTo(2);
        StorageInfo storageInfo2 = mAppSearchImpl.getStorageInfoForDatabase("package", "db2",
                /*callStatsBuilder=*/null);
        assertThat(storageInfo2.getBlobsSizeBytes()).isEqualTo(20 * 1024);
        assertThat(storageInfo2.getBlobsCount()).isEqualTo(1);
    }

    @Test
    public void testThrowsExceptionIfClosed() throws Exception {
        // Initial check that we could do something at first.
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        mAppSearchImpl.close();

        // Check all our public APIs
        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.getSchema(
                /*packageName=*/"package",
                /*databaseName=*/"database",
                /*callerAccess=*/mSelfCallerAccess,
                /*callStatsBuilder=*/null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.getDocument(
                "package", "database", "namespace", "id", Collections.emptyMap(),
                /*callStatsBuilder=*/null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.query(
                "package",
                "database",
                "query",
                new SearchSpec.Builder().build(),
                /*callerAccess=*/ null,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.globalQuery(
                "query",
                new SearchSpec.Builder().build(),
                mSelfCallerAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.getNextPage("package",
                /*nextPageToken=*/ 1L,
                /*maxResults=*/ Integer.MAX_VALUE,
                /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.invalidateNextPageToken(
                "package",
                /*nextPageToken=*/ 1L,
                /*callStatsBuilder=*/null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.reportUsage(
                "package", "database", "namespace", "id",
                /*usageTimestampMillis=*/ 1000L, /*systemUsage=*/ false,
                /*callStatsBuilder=*/null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.remove(
                "package", "database", "namespace", "id", /*removeStatsBuilder=*/ null,
                /*callStatsBuilder=*/ null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.removeByQuery(
                "package",
                "database",
                "query",
                new SearchSpec.Builder().build(),
                /*deletedIds=*/null,
                /*removeStatsBuilder=*/ null,
                /*callStatsBuilder=*/ null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.getStorageInfoForPackages(
                new ArraySet<>(Collections.singleton("package")),
                /*callStatsBuilder=*/null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.getStorageInfoForDatabase(
                "package", "database",
                /*callStatsBuilder=*/null));

        assertThrows(IllegalStateException.class, () -> mAppSearchImpl.persistToDisk(
                "package", BaseStats.CALL_TYPE_COMMIT_BLOB,
                PersistType.Code.FULL, /*logger=*/ null,
                /*callStatsBuilder=*/ null));
    }

    @Test
    public void testPutPersistsWithLiteFlush() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a document and persist it.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document);

        // Initialize a new instance of AppSearch to test initialization.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl appSearchImpl2 = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                 new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Initialization should trigger a recovery
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);

        // That document should be visible even from another instance.
        getResult = appSearchImpl2.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document);
        appSearchImpl2.close();
    }

    @Test
    public void testDeletePersistsWithLiteFlush() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add two documents and persist them.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace1", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document1);
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Delete the first document
        mAppSearchImpl.remove("package", "database", "namespace1", "id1", /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        mAppSearchImpl.persistToDisk("package",
                BaseStats.CALL_TYPE_REMOVE_DOCUMENT_BY_ID, PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThrows(AppSearchException.class, () -> mAppSearchImpl.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Initialize a new instance of AppSearch to test initialization.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl appSearchImpl2 = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                 new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Initialization should trigger a recovery
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);

        // Only the second document should be retrievable from another instance.
        assertThrows(AppSearchException.class, () -> appSearchImpl2.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = appSearchImpl2.getDocument("package", "database", "namespace1",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);
        appSearchImpl2.close();
    }

    @Test
    public void testDeleteByQueryPersistsWithLiteFlush() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add two documents and persist them.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace2", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document1);
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace2",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Delete the first document
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", "",
                new SearchSpec.Builder().addFilterNamespaces("namespace1").setTermMatch(
                        SearchSpec.TERM_MATCH_EXACT_ONLY).build(), deletedIds,
                /*statsBuilder=*/ null, /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id1");
        mAppSearchImpl.persistToDisk("package",
                BaseStats.CALL_TYPE_REMOVE_DOCUMENTS_BY_SEARCH,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThrows(AppSearchException.class, () -> mAppSearchImpl.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace2",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Initialize a new instance of AppSearch to test initialization.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl appSearchImpl2 = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                 new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Initialization should trigger a recovery
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);

        // Only the second document should be retrievable from another instance.
        assertThrows(AppSearchException.class, () -> appSearchImpl2.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = appSearchImpl2.getDocument("package", "database", "namespace2",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);
        appSearchImpl2.close();
    }

    @Test
    public void testPutPersistsWithoutRecoveryWithRecoveryProofFlush() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a document and persist it.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document);

        // Initialize a new instance of AppSearch to test initialization.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl appSearchImpl2 = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                 new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Initialization should NOT trigger a recovery
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);

        // That document should be visible even from another instance.
        getResult = appSearchImpl2.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document);
        appSearchImpl2.close();
    }

    @Test
    public void testDeletePersistsWithoutRecoveryWithRecoveryProofFlush() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add two documents and persist them.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace1", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document1);
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Delete the first document
        mAppSearchImpl.remove("package", "database", "namespace1", "id1", /*statsBuilder=*/ null,
                /*callStatsBuilder=*/null);
        mAppSearchImpl.persistToDisk("package",
                BaseStats.CALL_TYPE_REMOVE_DOCUMENT_BY_ID,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThrows(AppSearchException.class, () -> mAppSearchImpl.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Initialize a new instance of AppSearch to test initialization.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl appSearchImpl2 = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                 new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Initialization should NOT trigger a recovery.
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);

        // Only the second document should be retrievable from another instance.
        assertThrows(AppSearchException.class, () -> appSearchImpl2.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = appSearchImpl2.getDocument("package", "database", "namespace1",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);
        appSearchImpl2.close();
    }

    @Test
    public void testDeleteByQueryPersistsWithoutRecoveryWithRecoveryProofFlush() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add two documents and persist them.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace2", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument getResult = mAppSearchImpl.getDocument("package", "database", "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document1);
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace2",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Delete the first document
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", "",
                new SearchSpec.Builder().addFilterNamespaces("namespace1").setTermMatch(
                        SearchSpec.TERM_MATCH_EXACT_ONLY).build(), deletedIds,
                /*statsBuilder=*/ null, /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id1");
        mAppSearchImpl.persistToDisk("package",
                BaseStats.CALL_TYPE_REMOVE_DOCUMENTS_BY_SEARCH,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThrows(AppSearchException.class, () -> mAppSearchImpl.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = mAppSearchImpl.getDocument("package", "database", "namespace2",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);

        // Initialize a new instance of AppSearch to test initialization.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl appSearchImpl2 = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                 new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Initialization should NOT trigger a recovery.
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);

        // Only the second document should be retrievable from another instance.
        assertThrows(AppSearchException.class, () -> appSearchImpl2.getDocument("package",
                "database",
                "namespace1",
                "id1",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        getResult = appSearchImpl2.getDocument("package", "database", "namespace2",
                "id2",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document2);
        appSearchImpl2.close();
    }

    @Test
    public void testGetIcingSearchEngineStorageInfo_enableBlobStore() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add two documents
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace1", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        StorageInfoProto storageInfo = mAppSearchImpl.getRawStorageInfoProto(
                /*callStatsBuilder=*/ null);

        // Simple checks to verify if we can get correct StorageInfoProto from IcingSearchEngine
        // No need to cover all the fields
        assertThat(storageInfo.getTotalStorageSize()).isGreaterThan(0);
        assertThat(
                storageInfo.getDocumentStorageInfo().getNumAliveDocuments())
                .isEqualTo(2);
        // +2 (document and blob db) * (2 for VisibilitySchema +1 for VisibilityOverlay)
        assertThat(
                storageInfo.getSchemaStoreStorageInfo().getNumSchemaTypes())
                .isEqualTo(7);
    }

    @Test
    public void testGetIcingSearchEngineDebugInfo_enableBlobStore() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add two documents
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace1", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        DebugInfoProto debugInfo =
                mAppSearchImpl.getRawDebugInfoProto(DebugInfoVerbosity.Code.DETAILED);

        // Simple checks to verify if we can get correct DebugInfoProto from IcingSearchEngine
        // No need to cover all the fields
        assertThat(debugInfo.getDocumentInfo().getCorpusInfoList()).hasSize(1);
        assertThat(
                debugInfo.getDocumentInfo().getDocumentStorageInfo().getNumAliveDocuments())
                .isEqualTo(2);
        // +2 (document and blob db) * (2 for VisibilitySchema +1 for VisibilityOverlay)
        assertThat(debugInfo.getSchemaInfo().getSchema().getTypesList())
                .hasSize(7);
    }

    @Test
    public void testStatsIsLaunchVm() throws Exception {
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        IcingSearchEngineOptions options = mUnlimitedConfig.toIcingSearchEngineOptions(
                mAppSearchDir.getAbsolutePath(), /* isVmEnabled= */ true);
        IcingSearchEngine icingSearchEngine = new IcingSearchEngine(options);
        // the bit mask for only enable launch VM feature.
        int onlyLaunchVmFeature = 1;
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder)
                        .setIcingSearchEngine(icingSearchEngine)
                        .setLaunchVmFeatures(launchVmFeatures).build(),
                ALWAYS_OPTIMIZE);

        // Initialization and check initStats
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getEnabledFeatures()).isEqualTo(onlyLaunchVmFeature);

        // Set a schema and check SetSchemaStats
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        SetSchemaStats.Builder setSchemaStatsBuilder = new SetSchemaStats.Builder(
                "package", "database");
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                setSchemaStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats setSchemaStats = setSchemaStatsBuilder.build();
        assertThat(setSchemaStats.getEnabledFeatures()).isEqualTo(onlyLaunchVmFeature);

        // Add documents and test putDocumentStats.
        AppSearchLogger fakeLogger = new AppSearchLogger() {
            @Override
            public void logStats(@NonNull PutDocumentStats stats) {
                assertThat(stats.getEnabledFeatures()).isEqualTo(onlyLaunchVmFeature);
            }
        };
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                /*callStatsBuilder=*/null);

        List<GenericDocument> documents = new ArrayList<>();
        documents.add(document);
        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package1",
                "database1",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                PersistType.Code.LITE,
                /*callStatsBuilder=*/ null);

        QueryStats.Builder queryStatsBuilder =
                new QueryStats.Builder(QueryStats.VISIBILITY_SCOPE_LOCAL, "package")
                        .setDatabase("database");
        mAppSearchImpl.query(
                "package", "database", "",
                new SearchSpec.Builder().build(), /*callerAccess=*/ null, queryStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(queryStatsBuilder.build().getEnabledFeatures()).isEqualTo(onlyLaunchVmFeature);

        // Delete the document and check remove stats
        RemoveStats.Builder removeStatsBuilder = new RemoveStats.Builder(
                "package", "database");
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", "",
                new SearchSpec.Builder().addFilterNamespaces("namespace1").setTermMatch(
                        SearchSpec.TERM_MATCH_EXACT_ONLY).build(),
                deletedIds, removeStatsBuilder, /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id1");
        RemoveStats removeStats = removeStatsBuilder.build();
        assertThat(removeStats.getEnabledFeatures()).isEqualTo(onlyLaunchVmFeature);

        // Trigger optimize and check optimize stats
        OptimizeStats.Builder optimizeStatsBuilder = new OptimizeStats.Builder();
        mAppSearchImpl.optimize(optimizeStatsBuilder, /*callStatsBuilder=*/ null);
        OptimizeStats optimizeStats = optimizeStatsBuilder.build();
        assertThat(optimizeStats.getEnabledFeatures()).isEqualTo(onlyLaunchVmFeature);
    }

    @Test
    public void testStatsOnlyAiSealEnabled() throws Exception {
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // the bit mask for only enable launch VM feature.
        int noLaunchFeature = 0;
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setAiSealEnabled(true);
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder)
                        .setLaunchVmFeatures(launchVmFeatures)
                        .build(),
                ALWAYS_OPTIMIZE);

        // Initialization and check initStats
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Set a schema and check SetSchemaStats
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        SetSchemaStats.Builder setSchemaStatsBuilder = new SetSchemaStats.Builder(
                "package", "database");
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                setSchemaStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats setSchemaStats = setSchemaStatsBuilder.build();
        assertThat(setSchemaStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Add documents and test putDocumentStats.
        AppSearchLogger fakeLogger = new AppSearchLogger() {
            @Override
            public void logStats(@NonNull PutDocumentStats stats) {
                assertThat(stats.getEnabledFeatures()).isEqualTo(noLaunchFeature);
            }
        };
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                /*callStatsBuilder=*/null);

        List<GenericDocument> documents = new ArrayList<>();
        documents.add(document);

        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package1",
                "database1",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                PersistType.Code.LITE,
                /*callStatsBuilder=*/ null);

        QueryStats.Builder queryStatsBuilder =
                new QueryStats.Builder(QueryStats.VISIBILITY_SCOPE_LOCAL, "package")
                        .setDatabase("database");
        mAppSearchImpl.query(
                "package", "database", "",
                new SearchSpec.Builder().build(), /*callerAccess=*/ null, queryStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(queryStatsBuilder.build().getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Delete the document and check remove stats
        RemoveStats.Builder removeStatsBuilder = new RemoveStats.Builder(
                "package", "database");
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", "",
                new SearchSpec.Builder().addFilterNamespaces("namespace1").setTermMatch(
                        SearchSpec.TERM_MATCH_EXACT_ONLY).build(),
                deletedIds, removeStatsBuilder, /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id1");
        RemoveStats removeStats = removeStatsBuilder.build();
        assertThat(removeStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Trigger optimize and check optimize stats
        OptimizeStats.Builder optimizeStatsBuilder = new OptimizeStats.Builder();
        mAppSearchImpl.optimize(optimizeStatsBuilder, /*callStatsBuilder=*/ null);
        OptimizeStats optimizeStats = optimizeStatsBuilder.build();
        assertThat(optimizeStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);
    }

    @Test
    public void testStatsVmAndAiSealEnabled() throws Exception {
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // the bit mask for only enable launch VM feature.
        int launchVmAndAiSealFeature = 3;
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        launchVmFeatures.setAiSealEnabled(true);
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder)
                        .setLaunchVmFeatures(launchVmFeatures)
                        .build(),
                ALWAYS_OPTIMIZE);

        // Initialization and check initStats
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getEnabledFeatures()).isEqualTo(launchVmAndAiSealFeature);

        // Set a schema and check SetSchemaStats
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        SetSchemaStats.Builder setSchemaStatsBuilder = new SetSchemaStats.Builder(
                "package", "database");
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                setSchemaStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats setSchemaStats = setSchemaStatsBuilder.build();
        assertThat(setSchemaStats.getEnabledFeatures()).isEqualTo(launchVmAndAiSealFeature);

        // Add documents and test putDocumentStats.
        AppSearchLogger fakeLogger = new AppSearchLogger() {
            @Override
            public void logStats(@NonNull PutDocumentStats stats) {
                assertThat(stats.getEnabledFeatures()).isEqualTo(launchVmAndAiSealFeature);
            }
        };
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                /*callStatsBuilder=*/null);

        List<GenericDocument> documents = new ArrayList<>();
        documents.add(document);
        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package1",
                "database1",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                PersistType.Code.LITE,
                /*callStatsBuilder=*/ null);

        QueryStats.Builder queryStatsBuilder =
                new QueryStats.Builder(QueryStats.VISIBILITY_SCOPE_LOCAL, "package")
                        .setDatabase("database");
        mAppSearchImpl.query(
                "package", "database", "",
                new SearchSpec.Builder().build(), /*callerAccess=*/ null, queryStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(queryStatsBuilder.build().getEnabledFeatures())
                .isEqualTo(launchVmAndAiSealFeature);

        // Delete the document and check remove stats
        RemoveStats.Builder removeStatsBuilder = new RemoveStats.Builder(
                "package", "database");
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", "",
                new SearchSpec.Builder().addFilterNamespaces("namespace1").setTermMatch(
                        SearchSpec.TERM_MATCH_EXACT_ONLY).build(),
                deletedIds, removeStatsBuilder, /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id1");
        RemoveStats removeStats = removeStatsBuilder.build();
        assertThat(removeStats.getEnabledFeatures()).isEqualTo(launchVmAndAiSealFeature);

        // Trigger optimize and check optimize stats
        OptimizeStats.Builder optimizeStatsBuilder = new OptimizeStats.Builder();
        mAppSearchImpl.optimize(optimizeStatsBuilder, /*callStatsBuilder=*/ null);
        OptimizeStats optimizeStats = optimizeStatsBuilder.build();
        assertThat(optimizeStats.getEnabledFeatures()).isEqualTo(launchVmAndAiSealFeature);
    }

    @Test
    public void testStatsNoLaunchFeature() throws Exception {
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        // the bit mask for nothing enabled feature.
        int noLaunchFeature = 0;
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                 new AppSearchUserPlugins.Builder()
                        .setInitStatsBuilder(initStatsBuilder).build(),
                ALWAYS_OPTIMIZE);

        // Initialization and check initStats
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Set a schema and check SetSchemaStats
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        SetSchemaStats.Builder setSchemaStatsBuilder = new SetSchemaStats.Builder(
                "package", "database");
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                setSchemaStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        SetSchemaStats setSchemaStats = setSchemaStatsBuilder.build();
        assertThat(setSchemaStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Add documents and test putDocumentStats.
        AppSearchLogger fakeLogger = new AppSearchLogger() {
            @Override
            public void logStats(@NonNull PutDocumentStats stats) {
                assertThat(stats.getEnabledFeatures()).isEqualTo(noLaunchFeature);
            }
        };
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                /*callStatsBuilder=*/null);

        List<GenericDocument> documents = new ArrayList<>();
        documents.add(document);
        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package1",
                "database1",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                fakeLogger,
                PersistType.Code.LITE,
                /*callStatsBuilder=*/ null);

        QueryStats.Builder queryStatsBuilder =
                new QueryStats.Builder(QueryStats.VISIBILITY_SCOPE_LOCAL, "package")
                        .setDatabase("database");
        mAppSearchImpl.query(
                "package", "database", "",
                new SearchSpec.Builder().build(), /*callerAccess=*/ null, queryStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(queryStatsBuilder.build().getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Delete the document and check remove stats
        RemoveStats.Builder removeStatsBuilder = new RemoveStats.Builder(
                "package", "database");
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", "",
                new SearchSpec.Builder().addFilterNamespaces("namespace1").setTermMatch(
                        SearchSpec.TERM_MATCH_EXACT_ONLY).build(), deletedIds,
                removeStatsBuilder, /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id1");
        RemoveStats removeStats = removeStatsBuilder.build();
        assertThat(removeStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);

        // Trigger optimize and check optimize stats
        OptimizeStats.Builder optimizeStatsBuilder = new OptimizeStats.Builder();
        mAppSearchImpl.optimize(optimizeStatsBuilder, /*callStatsBuilder=*/ null);
        OptimizeStats optimizeStats = optimizeStatsBuilder.build();
        assertThat(optimizeStats.getEnabledFeatures()).isEqualTo(noLaunchFeature);
    }

    @Test
    public void testQueryStatsResultsSchema() throws Exception {
        // Set a schema and check SetSchemaStats
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("type1").build(),
                new AppSearchSchema.Builder("type2").build(),
                new AppSearchSchema.Builder("type3").build());
        SetSchemaStats.Builder setSchemaStatsBuilder = new SetSchemaStats.Builder(
                "package", "database");
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                setSchemaStatsBuilder,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        List<GenericDocument> documents = new ArrayList<>();
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace1", "id1", "type1").build();
        documents.add(document1);
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace1", "id2", "type2").build();
        documents.add(document2);
        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace1", "id3", "type3").build();
        documents.add(document3);

        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package",
                "database",
                documents,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                PersistType.Code.LITE,
                /*callStatsBuilder=*/ null);

        QueryStats.Builder queryStatsBuilder =
                new QueryStats.Builder(QueryStats.VISIBILITY_SCOPE_LOCAL, "package")
                        .setDatabase("database");
        mAppSearchImpl.query(
                "package",
                "database",
                "",
                new SearchSpec.Builder().build(),
                /*callerAccess=*/ null,
                queryStatsBuilder,
                /* callStatsBuilder= */ null);
        assertThat(queryStatsBuilder.build().getResultSchemas())
                .containsExactly("type1", "type2", "type3");

        queryStatsBuilder = new QueryStats.Builder(QueryStats.VISIBILITY_SCOPE_LOCAL, "package")
                .setDatabase("database");
        mAppSearchImpl.query(
                "package",
                "database",
                "",
                new SearchSpec.Builder().addFilterSchemas("type1", "type2").build(),
                /*callerAccess=*/ null,
                queryStatsBuilder,
                /* callStatsBuilder= */ null);
        assertThat(queryStatsBuilder.build().getResultSchemas()).containsExactly("type1", "type2");

        queryStatsBuilder = new QueryStats.Builder(QueryStats.VISIBILITY_SCOPE_LOCAL, "package")
                .setDatabase("database");
        mAppSearchImpl.query(
                "package",
                "database",
                "",
                new SearchSpec.Builder().addFilterSchemas("type1", "type4").build(),
                /*callerAccess=*/ null,
                queryStatsBuilder,
                /* callStatsBuilder= */ null);
        assertThat(queryStatsBuilder.build().getResultSchemas()).containsExactly("type1");
    }

    @Test
    public void testPersistToDiskStats() throws Exception {
        final List<PersistToDiskStats> loggedStats = new ArrayList<>();
        AppSearchLogger fakeLogger = new AppSearchLogger() {
            @Override
            public void logStats(@NonNull PersistToDiskStats stats) {
                loggedStats.add(stats);
                assertThat(stats.getPackageName()).isEqualTo("testPackage");
                assertThat(stats.getTriggerCallType()).isEqualTo(BaseStats.CALL_TYPE_PUT_DOCUMENTS);
                assertThat(stats.getPersistType()).isEqualTo(PersistType.Code.FULL);
                assertThat(stats.getStatusCode()).isEqualTo(AppSearchResult.RESULT_OK);
            }
        };

        mAppSearchImpl.persistToDisk("testPackage",
                BaseStats.CALL_TYPE_PUT_DOCUMENTS,
                PersistType.Code.FULL,
                fakeLogger,
                /*callStatsBuilder=*/null);
        assertThat(loggedStats).hasSize(1);
    }

    @Test
    public void testLimitConfig_DocumentSize() throws Exception {
        // Create a new mAppSearchImpl with a lower limit
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mTemporaryFolder.newFolder(), new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return 80;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert a document which is too large
        GenericDocument document = new GenericDocument.Builder<>(
                "this_namespace_is_long_to_make_the_doc_big", "id", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package",
                        "database",
                        document,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Document \"id\" for package \"package\" serialized to 99 bytes, which exceeds"
                        + " limit of 80 bytes");

        // Make sure this failure didn't increase our document count. We should still be able to
        // index 1 document.
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now we should get a failure
        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "type").build();
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document3,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 1 documents");
    }

    @Test
    public void testLimitConfig_maxAccumulatedResultBytes() throws Exception {
        // Create an AppSearchImpl instance with a small maxAccumulatedResultBytes threshold (e.g.
        // 500 bytes)
        AppSearchConfig configWithByteLimit =
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig() {
                            @Override
                            public int getMaxAccumulatedResultBytes() {
                                return 500;
                            }
                        },
                        new LocalStorageIcingOptionsConfig());
        AppSearchImpl appSearchImplWithByteLimit =
                AppSearchImpl.create(
                        mTemporaryFolder.newFolder(),
                        configWithByteLimit,
                        AppSearchUserPlugins.EMPTY,
                        ALWAYS_OPTIMIZE);

        try {
            // Set up schema and insert multiple documents
            List<AppSearchSchema> schemas =
                    ImmutableList.of(new AppSearchSchema.Builder("type").build());
            appSearchImplWithByteLimit.setSchema(
                    "package",
                    "database",
                    schemas,
                    /*visibilityConfigs=*/ Collections.emptyList(),
                    /*accountPropertyPaths=*/ ImmutableMap.of(),
                    /*forceOverride=*/ false,
                    /*version=*/ 1,
                    /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                    /*setSchemaStatsBuilder=*/ null,
                    /*callStatsBuilder=*/ null);

            for (int i = 0; i < 20; i++) {
                GenericDocument doc =
                        new GenericDocument.Builder<>("namespace", "id" + i, "type").build();
                appSearchImplWithByteLimit.putDocument(
                        "package",
                        "database",
                        doc,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                        /*callStatsBuilder=*/ null);
            }

            // Query requesting numPerPage = 20
            SearchSpec searchSpec =
                    new SearchSpec.Builder().setTermMatch(SearchSpec.TERM_MATCH_EXACT_ONLY).build();
            SearchResultPage searchResultPage =
                    appSearchImplWithByteLimit.query(
                            "package",
                            "database",
                            "",
                            searchSpec,
                            /*callerAccess=*/ null,
                            /*logger=*/ null,
                            /*callStatsBuilder=*/ null);

            // Because getMaxAccumulatedResultBytes is 500, AppSearchImpl should stop accumulating
            // pages early, returning fewer than 20 results with a valid nextPageToken.
            assertThat(searchResultPage.getResults().size()).isGreaterThan(0);
            assertThat(searchResultPage.getResults().size()).isLessThan(20);
            assertThat(searchResultPage.getNextPageToken())
                    .isNotEqualTo(SearchResultPage.EMPTY_PAGE_TOKEN);
        } finally {
            appSearchImplWithByteLimit.close();
        }
    }

    @Test
    public void testLimitConfig_Init() throws Exception {
        // Create a new mAppSearchImpl with a lower limit
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return 80;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index a document
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now we should get a failure
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 1 documents");

        // Close and reinitialize AppSearchImpl
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return 80;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Make sure the limit is maintained
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 1 documents");
    }

    @Test
    public void testLimitConfig_Remove() throws Exception {
        // Create a new mAppSearchImpl with a lower limit
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mTemporaryFolder.newFolder(), new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 3;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index 3 documents
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id2", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id3", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now we should get a failure
        GenericDocument document4 =
                new GenericDocument.Builder<>("namespace", "id4", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document4,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 3 documents");

        // Remove a document that doesn't exist
        assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.remove(
                        "package", "database", "namespace", "id4", /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null));

        // Should still fail
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document4,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 3 documents");

        // Remove a document that does exist
        mAppSearchImpl.remove(
                "package", "database", "namespace", "id2", /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);

        // Now doc4 should work
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document4,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // The next one should fail again
        e = assertThrows(AppSearchException.class, () -> mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id5", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 3 documents");
    }

    @Test
    public void testLimitConfig_DifferentPackages() throws Exception {
        // Create a new mAppSearchImpl with a lower limit
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 2;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database2",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database2",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index documents in package1/database1
        mAppSearchImpl.putDocument(
                "package1",
                "database1",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package1",
                "database2",
                new GenericDocument.Builder<>("namespace", "id2", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Indexing a third doc into package1 should fail (here we use database3)
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package1",
                        "database3",
                        new GenericDocument.Builder<>("namespace", "id3", "type").build(),
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package1\" exceeded limit of 2 documents");

        // Indexing a doc into package2 should succeed
        mAppSearchImpl.putDocument(
                "package2",
                "database1",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Reinitialize to make sure packages are parsed correctly on init
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 2;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // package1 should still be out of space
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package1",
                        "database4",
                        new GenericDocument.Builder<>("namespace", "id4", "type").build(),
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package1\" exceeded limit of 2 documents");

        // package2 has room for one more
        mAppSearchImpl.putDocument(
                "package2",
                "database2",
                new GenericDocument.Builder<>("namespace", "id2", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // now package2 really is out of space
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package2",
                        "database3",
                        new GenericDocument.Builder<>("namespace", "id3", "type").build(),
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package2\" exceeded limit of 2 documents");
    }

    @Test
    public void testLimitConfig_RemoveByQuery() throws Exception {
        // Create a new mAppSearchImpl with a lower limit
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mTemporaryFolder.newFolder(), new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 3;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index 3 documents
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type")
                        .setPropertyString("body", "tablet")
                        .build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id2", "type")
                        .setPropertyString("body", "tabby")
                        .build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id3", "type")
                        .setPropertyString("body", "grabby")
                        .build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now we should get a failure
        GenericDocument document4 =
                new GenericDocument.Builder<>("namespace", "id4", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document4,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 3 documents");

        // Run removebyquery, deleting nothing
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery(
                "package",
                "database",
                "nothing",
                new SearchSpec.Builder().build(),
                deletedIds,
                /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);
        assertThat(deletedIds).isEmpty();

        // Should still fail
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document4,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 3 documents");

        // Remove "tab*"
        mAppSearchImpl.removeByQuery(
                "package",
                "database",
                "tab",
                new SearchSpec.Builder().build(),
                deletedIds,
                /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace");
        assertThat(deletedIds.get("namespace")).containsExactly("id1", "id2");

        // Now doc4 and doc5 should work
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document4,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id5", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // We only deleted 2 docs so the next one should fail again
        e = assertThrows(AppSearchException.class, () -> mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id6", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 3 documents");
    }

    @Test
    public void testRemoveByQuery_withJoinSpec_throwsException() {
        Exception e = assertThrows(IllegalArgumentException.class,
                () -> mAppSearchImpl.removeByQuery(
                        /*packageName=*/"",
                        /*databaseName=*/"",
                        /*queryExpression=*/"",
                        new SearchSpec.Builder()
                                .setJoinSpec(new JoinSpec.Builder("childProp").build())
                                .build(),
                        /*deletedIds=*/null,
                        /*removeStatsBuilder=*/null,
                        /*callStatsBuilder=*/null));
        assertThat(e.getMessage()).isEqualTo(
                "JoinSpec not allowed in removeByQuery, but JoinSpec was provided");
    }

    @Test
    public void testLimitConfig_Replace() throws Exception {
        // Create a new mAppSearchImpl with a lower limit
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mTemporaryFolder.newFolder(), new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 2;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(
                                new AppSearchSchema.StringPropertyConfig.Builder("body").build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index a document
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type")
                        .setPropertyString("body", "id1.orig")
                        .build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        // Replace it with another doc
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type")
                        .setPropertyString("body", "id1.new")
                        .build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Index id2. This should pass but only because we check for replacements.
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id2", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now we should get a failure on id3
        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document3,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 2 documents");
    }

    @Test
    public void testLimitConfig_ReplaceReinit() throws Exception {
        // Create a new mAppSearchImpl with a lower limit
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 2;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("type")
                        .addProperty(
                                new AppSearchSchema.StringPropertyConfig.Builder("body").build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index a document
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type")
                        .setPropertyString("body", "id1.orig")
                        .build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        // Replace it with another doc
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type")
                        .setPropertyString("body", "id1.new")
                        .build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Reinitialize to make sure replacements are correctly accounted for by init
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 2;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Index id2. This should pass but only because we check for replacements.
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id2", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now we should get a failure on id3
        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                "package",
                "database",
                document3,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 2 documents");
    }

    @Test
    public void testLimitConfig_suggestion() throws Exception {
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 0;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return 2;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.searchSuggestion(
                        "package",
                        "database",
                        /*suggestionQueryExpression=*/"t",
                        new SearchSuggestionSpec.Builder(/*totalResultCount=*/10).build(),
                        new CallerAccess("package"),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_INVALID_ARGUMENT);
        assertThat(e).hasMessageThat().contains(
                "Trying to get 10 suggestion results, which exceeds limit of 2");
    }

    @Test
    public void testLimitConfig_belowLimitStartThreshold_limitHasNoEffect() throws Exception {
        // Create a new mAppSearchImpl with a low limit, but a higher limit start threshold.
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 3;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index a document
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // We should still be able to index another document even though we are over the
        // getPerPackageDocumentCountLimit threshold.
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package", "database", document2, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
    }

    @Test
    public void testLimitConfig_aboveLimitStartThreshold_limitTakesEffect() throws Exception {
        // Create a new mAppSearchImpl with a low limit, but a higher limit start threshold.
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 3;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schemas for thress packages
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package3",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index a document
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // We should still be able to index another document even though we are over the
        // getPerPackageDocumentCountLimit threshold.
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package", "database", document2, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Index a document in another package. We will now be at the limit start threshold.
        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "type").build();
        mAppSearchImpl.putDocument(
                "package2", "database", document3, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Both packages are at the maxPerPackageDocumentLimitCount and the limit is in force.
        // Neither should be able to add another document.
        GenericDocument document4 =
                new GenericDocument.Builder<>("namespace", "id4", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package",
                        "database",
                        document4,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 1 documents");

        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package2",
                        "database",
                        document4,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package2\" exceeded limit of 1 documents");

        // A new package should still be able to add a document however.
        mAppSearchImpl.putDocument(
                "package3", "database", document4, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
    }

    @Test
    public void testLimitConfig_replacement_doesntTriggerLimitStartThreshold() throws Exception {
        // Create a new mAppSearchImpl with a low limit, but a higher limit start threshold.
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 3;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index two documents
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package", "database", document2, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Now Index a replacement. This should not trigger the DocumentCountLimitStartThreshold
        // because the total number of living documents should still be two.
        mAppSearchImpl.putDocument(
                "package", "database", document2, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // We should be able to index one more document before triggering the limit.
        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "type").build();
        mAppSearchImpl.putDocument(
                "package", "database", document3, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
    }

    @Test
    public void testLimitConfig_remove_deactivatesDocumentCountLimit() throws Exception {
        // Create a new mAppSearchImpl with a low limit, but a higher limit start threshold.
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 3;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index three documents in "package" and one in "package2". This will mean four total
        // documents in the system which will exceed the limit start threshold of three. The limit
        // will be in force and neither package will be able to documents.
        mAppSearchImpl.putDocument(
                "package",
                "database",
                new GenericDocument.Builder<>("namespace", "id1", "type").build(),
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type").build();
        mAppSearchImpl.putDocument(
                "package", "database", document2, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "type").build();
        mAppSearchImpl.putDocument(
                "package", "database", document3, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument document4 =
                new GenericDocument.Builder<>("namespace", "id4", "type").build();
        mAppSearchImpl.putDocument(
                "package2", "database", document4, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // The limit is in force. We should be unable to index another document. Even after we
        // delete one document, the system is still over the limit start threshold.
        GenericDocument document5 =
                new GenericDocument.Builder<>("namespace", "id5", "type").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package",
                        "database",
                        document5,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 1 documents");

        mAppSearchImpl.remove(
                "package", "database", "namespace", "id2", /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);
        e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package",
                        "database",
                        document5,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 1 documents");

        // Removing another document will bring the system below the limit start threshold. Now,
        // adding another document can succeed.
        mAppSearchImpl.remove(
                "package", "database", "namespace", "id3", /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);
        mAppSearchImpl.putDocument(
                "package", "database", document5, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
    }

    @Test
    public void testLimitConfig_removeByQuery_deactivatesDocumentCountLimit() throws Exception {
        // Create a new mAppSearchImpl with a low limit, but a higher limit start threshold.
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder, new AppSearchConfigImpl(new LimitConfig() {
                    @Override
                    public int getMaxDocumentSizeBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getPerPackageDocumentCountLimit() {
                        return 1;
                    }

                    @Override
                    public int getDocumentCountLimitStartThreshold() {
                        return 3;
                    }

                    @Override
                    public int getMaxSuggestionCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxOpenBlobCount() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxAccumulatedResultBytes() {
                        return Integer.MAX_VALUE;
                    }

                    @Override
                    public int getMaxByteLimitForBatchPut() {
                        return getMaxDocumentSizeBytes();
                    }
                }, new LocalStorageIcingOptionsConfig()),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Insert schema
        AppSearchSchema schema =
                new AppSearchSchema.Builder("type")
                        .addProperty(
                                new AppSearchSchema.StringPropertyConfig.Builder("number")
                                        .setIndexingType(
                                                AppSearchSchema.StringPropertyConfig.
                                                        INDEXING_TYPE_PREFIXES)
                                        .setTokenizerType(
                                                AppSearchSchema.StringPropertyConfig.
                                                        TOKENIZER_TYPE_PLAIN)
                                        .build())
                        .addProperty(
                                new AppSearchSchema.StringPropertyConfig.Builder("evenOdd")
                                        .setIndexingType(
                                                AppSearchSchema.StringPropertyConfig.
                                                        INDEXING_TYPE_PREFIXES)
                                        .setTokenizerType(
                                                AppSearchSchema.StringPropertyConfig.
                                                        TOKENIZER_TYPE_PLAIN)
                                        .build())
                        .build();
        List<AppSearchSchema> schemas = Collections.singletonList(schema);

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Index three documents in "package" and one in "package2". This will mean four total
        // documents in the system which will exceed the limit start threshold of three. The limit
        // will be in force and neither package will be able to documents.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace", "id1", "type")
                        .setPropertyString("number","first")
                        .setPropertyString("evenOdd", "odd").build();
        mAppSearchImpl.putDocument("package", "database", document1,
                /*sendChangeNotifications=*/ false, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "type")
                        .setPropertyString("number","second")
                        .setPropertyString("evenOdd", "even").build();
        mAppSearchImpl.putDocument(
                "package", "database", document2, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument document3 =
                new GenericDocument.Builder<>("namespace", "id3", "type")
                        .setPropertyString("number","third")
                        .setPropertyString("evenOdd", "odd").build();
        mAppSearchImpl.putDocument(
                "package", "database", document3, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument document4 =
                new GenericDocument.Builder<>("namespace", "id4", "type")
                        .setPropertyString("number","fourth")
                        .setPropertyString("evenOdd", "even").build();
        mAppSearchImpl.putDocument(
                "package2", "database", document4, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // The limit is in force. We should be unable to index another document.
        GenericDocument document5 =
                new GenericDocument.Builder<>("namespace", "id5", "type")
                        .setPropertyString("number","five")
                        .setPropertyString("evenOdd", "odd").build();
        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.putDocument(
                        "package",
                        "database",
                        document5,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                /*callStatsBuilder=*/ null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 1 documents");

        // Remove two documents by query. Now we should be under the limit and be able to add
        // another document.
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", "evenOdd:odd",
                new SearchSpec.Builder().build(), deletedIds, /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);
        assertThat(deletedIds).containsKey("namespace");
        assertThat(deletedIds.get("namespace")).containsExactly("id1", "id3");
        mAppSearchImpl.putDocument(
                "package", "database", document5, /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
    }

    @Test
    public void testLimitConfig_activeWriteFds() throws Exception {
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        AppSearchConfig config = new AppSearchConfigImpl(new LimitConfig() {
            @Override
            public int getMaxDocumentSizeBytes() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getPerPackageDocumentCountLimit() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getDocumentCountLimitStartThreshold() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getMaxSuggestionCount() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getMaxOpenBlobCount() {
                return 2;
            }

            @Override
            public int getMaxAccumulatedResultBytes() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getMaxByteLimitForBatchPut() {
                return getMaxDocumentSizeBytes();
            }
        }, new LocalStorageIcingOptionsConfig());
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                config,
                new AppSearchUserPlugins.Builder().setRevocableFileDescriptorStore(
                        new JetpackRevocableFileDescriptorStore(config)).build(),
                ALWAYS_OPTIMIZE);
        // We could open only 2 fds per package.
        byte[] data1 = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest1 = calculateDigest(data1);
        AppSearchBlobHandle handle1 = AppSearchBlobHandle.createWithSha256(
                digest1, "package", "db1", "ns");
        ParcelFileDescriptor writer1 = mAppSearchImpl.openWriteBlob("package", "db1", handle1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);

        byte[] data2 = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest2 = calculateDigest(data2);
        AppSearchBlobHandle handle2 = AppSearchBlobHandle.createWithSha256(
                digest2, "package", "db1", "ns");
        ParcelFileDescriptor writer2 = mAppSearchImpl.openWriteBlob("package", "db1", handle2,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);

        // Open 3rd fd will fail.
        byte[] data3 = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest3 = calculateDigest(data3);
        AppSearchBlobHandle handle3 = AppSearchBlobHandle.createWithSha256(
                digest3, "package", "db1", "ns");
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.openWriteBlob("package", "db1", handle3,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"package\" exceeded limit of 2 opened file descriptors. "
                        + "Some file descriptors must be closed to open additional ones.");
    }

    @Test
    public void testLimitConfig_activeReadFds() throws Exception {
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        AppSearchConfig config = new AppSearchConfigImpl(new LimitConfig() {
            @Override
            public int getMaxDocumentSizeBytes() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getPerPackageDocumentCountLimit() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getDocumentCountLimitStartThreshold() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getMaxSuggestionCount() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getMaxOpenBlobCount() {
                return 2;
            }

            @Override
            public int getMaxAccumulatedResultBytes() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getMaxByteLimitForBatchPut() {
                return getMaxDocumentSizeBytes();
            }
        }, new LocalStorageIcingOptionsConfig());
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                config,
                new AppSearchUserPlugins.Builder().setRevocableFileDescriptorStore(
                        new JetpackRevocableFileDescriptorStore(config)).build(),
                ALWAYS_OPTIMIZE);

        // Write and commit one blob
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, mContext.getPackageName(), "db1", "ns");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob(
                mContext.getPackageName(), "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        mAppSearchImpl.commitBlob(mContext.getPackageName(), "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /*callStatsBuilder=*/null);

        ParcelFileDescriptor reader1 =
                mAppSearchImpl.openReadBlob(mContext.getPackageName(), "db1", handle,
                mSelfCallerAccess,
                /*callStatsBuilder=*/null);
        ParcelFileDescriptor reader2 =
                mAppSearchImpl.openReadBlob(mContext.getPackageName(), "db1", handle,
                mSelfCallerAccess,
                /*callStatsBuilder=*/null);
        // Open 3rd fd will fail.
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.openReadBlob(mContext.getPackageName(), "db1", handle,
                mSelfCallerAccess,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"" + mContext.getPackageName() + "\" exceeded limit of 2 opened file "
                        + "descriptors. Some file descriptors must be closed to open additional "
                        + "ones.");

        // Open new fd for write will also fail since read and write share the same limit.
        byte[] data2 = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest2 = calculateDigest(data2);
        AppSearchBlobHandle handle2 = AppSearchBlobHandle.createWithSha256(
                digest2, mContext.getPackageName(), "db1", "ns");
        e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.openWriteBlob(mContext.getPackageName(), "db1", handle2,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"" + mContext.getPackageName() + "\" exceeded limit of 2 opened file "
                        + "descriptors. Some file descriptors must be closed to open additional "
                        + "ones.");

        // Close 1st fd and open 3rd fd will success
        reader1.close();
        ParcelFileDescriptor reader3 =
                mAppSearchImpl.openReadBlob(mContext.getPackageName(), "db1", handle,
                mSelfCallerAccess,
                /*callStatsBuilder=*/null);

        // GlobalOpenRead will share same limit.
        e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.globalOpenReadBlob(handle, mSelfCallerAccess,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"" + mContext.getPackageName() + "\" exceeded limit of 2 opened file "
                        + "descriptors. Some file descriptors must be closed to open additional "
                        + "ones.");
        // Close 2st fd and global open fd will success
        reader2.close();
        ParcelFileDescriptor reader4 = mAppSearchImpl.globalOpenReadBlob(handle, mSelfCallerAccess,
                /*callStatsBuilder=*/null);

        // Keep opening will fail
        e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.openReadBlob(mContext.getPackageName(), "db1", handle,
                mSelfCallerAccess,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"" + mContext.getPackageName() + "\" exceeded limit of 2 opened file "
                        + "descriptors. Some file descriptors must be closed to open additional "
                        + "ones.");
        e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.globalOpenReadBlob(handle, mSelfCallerAccess,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(RESULT_OUT_OF_SPACE);
        assertThat(e).hasMessageThat().contains(
                "Package \"" + mContext.getPackageName() + "\" exceeded limit of 2 opened file "
                        + "descriptors. Some file descriptors must be closed to open additional "
                        + "ones.");

        reader3.close();
        reader4.close();
    }

    /**
     * Ensure that it is okay to register the same observer for multiple packages and that removing
     * the observer for one package doesn't remove it for the other.
     */
    @Test
    public void testRemoveObserver_onlyAffectsOnePackage() throws Exception {
        final String fakePackage = "com.android.appsearch.fake.package";

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                /*schemas=*/ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/false,
                /*version=*/0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer twice, on different packages.
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/fakePackage,
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Insert a valid doc
        GenericDocument validDoc =
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                validDoc,
                /*sendChangeNotifications=*/ true,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Dispatch notifications and empty the observers
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        observer.clear();

        // Remove the observer from the fake package
        mAppSearchImpl.unregisterObserverCallback(fakePackage, observer);

        // Index a second document
        GenericDocument doc2 = new GenericDocument.Builder<>("namespace1", "id2", "Type1").build();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                doc2,
                /*sendChangeNotifications=*/ true,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Observer should still have received this data from its registration on
        // context.getPackageName(), as we only removed the copy from fakePackage.
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).containsExactly(
                new DocumentChangeInfo(
                        mContext.getPackageName(),
                        "database1",
                        "namespace1",
                        "Type1",
                        /*changedDocumentIds=*/ImmutableSet.of("id2")));
    }

    @Test
    public void testGetGlobalDocumentThrowsExceptionWhenNotVisible() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        VisibilityChecker mockVisibilityChecker = createMockVisibilityChecker(false);
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a document and persist it.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.globalGetDocument(
                        "package",
                        "database",
                        "namespace1",
                        "id1",
                        /*typePropertyPaths=*/Collections.emptyMap(),
                        /*callerAccess=*/mSelfCallerAccess,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo("Document (namespace1, id1) not found.");
    }

    @Test
    public void testGetGlobalDocument() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        VisibilityChecker mockVisibilityChecker = createMockVisibilityChecker(true);
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a document and persist it.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        GenericDocument getResult = mAppSearchImpl.globalGetDocument(
                "package",
                "database",
                "namespace1",
                "id1",
                /*typePropertyPaths=*/Collections.emptyMap(),
                /*callerAccess=*/mSelfCallerAccess,
                /*callStatsBuilder=*/null);
        assertThat(getResult).isEqualTo(document);
    }

    @Test
    public void getGlobalDocumentTest_notFound() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        VisibilityChecker mockVisibilityChecker = createMockVisibilityChecker(true);
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a document and persist it.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        AppSearchException e = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.globalGetDocument(
                        "package",
                        "database",
                        "namespace1",
                        "id2",
                        /*typePropertyPaths=*/Collections.emptyMap(),
                        /*callerAccess=*/mSelfCallerAccess,
                /*callStatsBuilder=*/null));
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo("Document (namespace1, id2) not found.");
    }

    @Test
    public void getGlobalDocumentNoAccessNoFileHasSameException() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("type").build());
        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        VisibilityChecker mockVisibilityChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                return callerAccess.getCallingPackageName().equals("visiblePackage");
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };

        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a document and persist it.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace1", "id1", "type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.LITE, /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        AppSearchException unauthorizedException = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.globalGetDocument(
                        "package",
                        "database",
                        "namespace1",
                        "id1",
                        /*typePropertyPaths=*/Collections.emptyMap(),
                        new CallerAccess(/*callingPackageName=*/"invisiblePackage"),
                        /*callStatsBuilder=*/ null));

        mAppSearchImpl.remove("package", "database", "namespace1", "id1",
                /*removeStatsBuilder=*/null,
                /*callStatsBuilder=*/null);

        AppSearchException noDocException = assertThrows(AppSearchException.class, () ->
                mAppSearchImpl.globalGetDocument(
                        "package",
                        "database",
                        "namespace1",
                        "id1",
                        /*typePropertyPaths=*/Collections.emptyMap(),
                        new CallerAccess(/*callingPackageName=*/"visiblePackage"),
                        /*callStatsBuilder=*/ null));

        assertThat(noDocException.getResultCode()).isEqualTo(unauthorizedException.getResultCode());
        assertThat(noDocException.getMessage()).isEqualTo(unauthorizedException.getMessage());
    }

    @Test
    public void testSetVisibility() throws Exception {
        InternalVisibilityConfig visibilityConfig = new InternalVisibilityConfig.Builder("Email")
                .setNotDisplayedBySystem(true)
                .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .build();
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());

        // Set schema Email to AppSearch database1 with a visibility document
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        String prefix = PrefixUtil.createPrefix("package", "database1");

        // assert the visibility document is saved.
        InternalVisibilityConfig expectedDocument =
                new InternalVisibilityConfig.Builder(prefix + "Email")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix + "Email"))
                .isEqualTo(expectedDocument);
        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        InternalVisibilityConfig actualDocument =
                VisibilityToDocumentConverter.createInternalVisibilityConfig(
                        mAppSearchImpl.getDocument(
                                VISIBILITY_PACKAGE_NAME,
                                DOCUMENT_VISIBILITY_DATABASE_NAME,
                                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                                /*id=*/ prefix + "Email",
                                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null),
                        /*androidVOverlayDocument=*/null);
        assertThat(actualDocument).isEqualTo(expectedDocument);
    }

    @Test
    public void testSetVisibility_existingVisibilitySettingRetains() throws Exception {
        // Create Visibility Document for Email1
        InternalVisibilityConfig visibilityConfig1 = new InternalVisibilityConfig.Builder("Email1")
                .setNotDisplayedBySystem(true)
                .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .build();
        List<AppSearchSchema> schemas1 =
                Collections.singletonList(new AppSearchSchema.Builder("Email1").build());

        // Set schema Email1 to package1 with a visibility document
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package1",
                "database",
                schemas1,
                /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig1),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        String prefix1 = PrefixUtil.createPrefix("package1", "database");

        // assert the visibility document is saved.
        InternalVisibilityConfig expectedDocument1 =
                new InternalVisibilityConfig.Builder(prefix1 + "Email1")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix1 + "Email1"))
                .isEqualTo(expectedDocument1);
        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        InternalVisibilityConfig actualDocument1 =
                VisibilityToDocumentConverter.createInternalVisibilityConfig(
                        mAppSearchImpl.getDocument(
                                VISIBILITY_PACKAGE_NAME,
                                DOCUMENT_VISIBILITY_DATABASE_NAME,
                                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                                /*id=*/ prefix1 + "Email1",
                                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null),
                        /*androidVOverlayDocument=*/null);

        assertThat(actualDocument1).isEqualTo(expectedDocument1);

        // Create Visibility Document for Email2
        InternalVisibilityConfig visibilityConfig2 = new InternalVisibilityConfig.Builder("Email2")
                .setNotDisplayedBySystem(false)
                .addVisibleToPackage(new PackageIdentifier("pkgFoo", new byte[32]))
                .build();
        List<AppSearchSchema> schemas2 =
                Collections.singletonList(new AppSearchSchema.Builder("Email2").build());

        // Set schema Email2 to package1 with a visibility document
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package2",
                "database",
                schemas2,
                /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig2),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        String prefix2 = PrefixUtil.createPrefix("package2", "database");

        // assert the visibility document is saved.
        InternalVisibilityConfig expectedDocument2 =
                new InternalVisibilityConfig.Builder(prefix2 + "Email2")
                        .setNotDisplayedBySystem(false)
                        .addVisibleToPackage(new PackageIdentifier("pkgFoo", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix2 + "Email2"))
                .isEqualTo(expectedDocument2);
        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        InternalVisibilityConfig actualDocument2 =
                VisibilityToDocumentConverter.createInternalVisibilityConfig(
                        mAppSearchImpl.getDocument(
                                VISIBILITY_PACKAGE_NAME,
                                DOCUMENT_VISIBILITY_DATABASE_NAME,
                                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                                /*id=*/ prefix2 + "Email2",
                                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null),
                        /*androidVOverlayDocument=*/null);
        assertThat(actualDocument2).isEqualTo(expectedDocument2);

        // Check the existing visibility document retains.
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix1 + "Email1"))
                .isEqualTo(expectedDocument1);
        // Verify the VisibilityDocument is saved to AppSearchImpl.
        actualDocument1 = VisibilityToDocumentConverter.createInternalVisibilityConfig(
                mAppSearchImpl.getDocument(
                        VISIBILITY_PACKAGE_NAME,
                        DOCUMENT_VISIBILITY_DATABASE_NAME,
                        VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                        /*id=*/ prefix1 + "Email1",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null),
                /*androidVOverlayDocument=*/null);
        assertThat(actualDocument1).isEqualTo(expectedDocument1);
    }

    @Test
    public void testSetVisibility_removeVisibilitySettings() throws Exception {
        // Create a non-all-default visibility document
        InternalVisibilityConfig visibilityConfig = new InternalVisibilityConfig.Builder("Email")
                .setNotDisplayedBySystem(true)
                .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .build();

        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());

        // Set schema Email and its visibility document to AppSearch database1
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        String prefix = PrefixUtil.createPrefix("package", "database1");
        InternalVisibilityConfig expectedDocument =
                new InternalVisibilityConfig.Builder(prefix + "Email")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix + "Email"))
                .isEqualTo(expectedDocument);
        InternalVisibilityConfig actualDocument =
                VisibilityToDocumentConverter.createInternalVisibilityConfig(
                        mAppSearchImpl.getDocument(
                                VISIBILITY_PACKAGE_NAME,
                                DOCUMENT_VISIBILITY_DATABASE_NAME,
                                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                                /*id=*/ prefix + "Email",
                                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null),
                        /*androidVOverlayDocument=*/null);
        assertThat(actualDocument).isEqualTo(expectedDocument);

        // Set schema Email and its all-default visibility document to AppSearch database1
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ ImmutableList.of(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        // All-default visibility document won't be saved in AppSearch.
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked.getVisibility(prefix + "Email"))
                .isNull();
        // Verify the InternalVisibilityConfig is removed from AppSearchImpl.
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        VISIBILITY_PACKAGE_NAME,
                        DOCUMENT_VISIBILITY_DATABASE_NAME,
                        VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                        /*id=*/ prefix + "Email",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Document (VS#Pkg$VS#Db/, package$database1/Email) not found.");
    }

    @Test
    public void testRemoveVisibility_noRemainingSettings() throws Exception {
        // Create a non-all-default visibility document
        InternalVisibilityConfig visibilityConfig = new InternalVisibilityConfig.Builder("Email")
                .setNotDisplayedBySystem(true)
                .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .build();

        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());

        // Set schema Email and its visibility document to AppSearch database1
        mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ ImmutableList.of(visibilityConfig),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        String prefix = PrefixUtil.createPrefix("package", "database1");
        InternalVisibilityConfig expectedDocument =
                new InternalVisibilityConfig.Builder(prefix + "Email")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix + "Email"))
                .isEqualTo(expectedDocument);
        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        InternalVisibilityConfig actualDocument =
                VisibilityToDocumentConverter.createInternalVisibilityConfig(
                        mAppSearchImpl.getDocument(
                                VISIBILITY_PACKAGE_NAME,
                                DOCUMENT_VISIBILITY_DATABASE_NAME,
                                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                                /*id=*/ prefix + "Email",
                                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null),
                        /*androidVOverlayDocument=*/null);
        assertThat(actualDocument).isEqualTo(expectedDocument);

        // remove the schema and visibility setting from AppSearch
        mAppSearchImpl.setSchema(
                "package",
                "database1",
                /*schemas=*/ new ArrayList<>(),
                /*visibilityConfigs=*/ ImmutableList.of(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);

        // add the schema back with an all default visibility setting.
        mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ ImmutableList.of(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        // All-default visibility document won't be saved in AppSearch.
        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked.getVisibility(prefix + "Email"))
                .isNull();
        // Verify there is no visibility setting for the schema.
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        VISIBILITY_PACKAGE_NAME,
                        DOCUMENT_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                        /*id=*/ prefix + "Email",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Document (VS#Pkg$VS#Db/, package$database1/Email) not found.");
    }

    @Test
    public void testCloseAndReopen_visibilityInfoRetains() throws Exception {
        // set Schema and visibility to AppSearch
        InternalVisibilityConfig visibilityConfig = new InternalVisibilityConfig.Builder("Email")
                .setNotDisplayedBySystem(true)
                .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .build();
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "packageName",
                "databaseName",
                schemas,
                ImmutableList.of(visibilityConfig),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // close and re-open AppSearchImpl, the visibility document retains
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        String prefix = PrefixUtil.createPrefix("packageName", "databaseName");
        InternalVisibilityConfig expectedDocument =
                new InternalVisibilityConfig.Builder(prefix + "Email")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();

        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix + "Email"))
                .isEqualTo(expectedDocument);
        // Verify the InternalVisibilityConfig is saved to AppSearchImpl.
        InternalVisibilityConfig actualDocument =
                VisibilityToDocumentConverter.createInternalVisibilityConfig(
                        mAppSearchImpl.getDocument(
                                VISIBILITY_PACKAGE_NAME,
                                DOCUMENT_VISIBILITY_DATABASE_NAME,
                                VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                                /*id=*/ prefix + "Email",
                                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null),
                        /*androidVOverlayDocument=*/null);
        assertThat(actualDocument).isEqualTo(expectedDocument);

        // remove schema and visibility document
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "packageName",
                "databaseName",
                /*schemas=*/ ImmutableList.of(),
                /*visibilityConfigs=*/ ImmutableList.of(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // close and re-open AppSearchImpl, the visibility document removed
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        assertThat(mAppSearchImpl.mDocumentVisibilityStoreLocked
                .getVisibility(prefix + "Email")).isNull();
        // Verify the InternalVisibilityConfig is removed from AppSearchImpl.
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        VISIBILITY_PACKAGE_NAME,
                        DOCUMENT_VISIBILITY_DATABASE_NAME,
                        VisibilityToDocumentConverter.VISIBILITY_DOCUMENT_NAMESPACE,
                        /*id=*/ prefix + "Email",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e).hasMessageThat().contains(
                "Document (VS#Pkg$VS#Db/, packageName$databaseName/Email) not found.");
    }

    @Test
    public void testGetSchema_global() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Type").build());

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        VisibilityChecker mockVisibilityChecker = createMockVisibilityChecker(true);
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add a schema type that is not displayed by the system
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ImmutableList.of(
                        new InternalVisibilityConfig.Builder("Type")
                                .setNotDisplayedBySystem(true).build()),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/false,
                /*version=*/0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Get this schema as another package
        GetSchemaResponse getResponse = mAppSearchImpl.getSchema(
                "package",
                "database",
                new CallerAccess(/*callingPackageName=*/"com.android.appsearch.fake.package"),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).containsExactlyElementsIn(schemas);
        assertThat(getResponse.getSchemaTypesNotDisplayedBySystem()).containsExactly("Type");
    }

    @Test
    public void testGetSchema_nonExistentApp() throws Exception {
        // Add a schema. The test loses meaning if the schema is completely empty.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                Collections.singletonList(new AppSearchSchema.Builder("Type").build()),
                /*visibilityConfigs=*/ImmutableList.of(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/false,
                /*version=*/0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Try to get the schema of a nonexistent package.
        GetSchemaResponse getResponse = mAppSearchImpl.getSchema(
                "com.android.appsearch.fake.package",
                "database",
                new CallerAccess(/*callingPackageName=*/"package"),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).isEmpty();
        assertThat(getResponse.getSchemaTypesNotDisplayedBySystem()).isEmpty();
    }

    @Test
    public void testGetSchema_noAccess() throws Exception {
        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Type").build());
        // Add a schema type
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ImmutableList.of(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/false,
                /*version=*/1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        GetSchemaResponse getResponse = mAppSearchImpl.getSchema(
                "package",
                "database",
                new CallerAccess(/*callingPackageName=*/
                        "com.android.appsearch.fake.package"),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).isEmpty();
        assertThat(getResponse.getSchemaTypesNotDisplayedBySystem()).isEmpty();
        assertThat(getResponse.getVersion()).isEqualTo(0);

        // Make sure the test is hooked up right by calling getSchema with the same parameters but
        // from the same package
        getResponse = mAppSearchImpl.getSchema(
                "package",
                "database",
                new CallerAccess(/*callingPackageName=*/"package"),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).containsExactlyElementsIn(schemas);
    }

    @Test
    public void testGetSchema_global_partialAccess() throws Exception {
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("VisibleType").build(),
                new AppSearchSchema.Builder("PrivateType").build());

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        VisibilityChecker mockVisibilityChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                return prefixedSchema.endsWith("VisibleType");
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };

        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(mockVisibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add two schema types that are not displayed by the system.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ImmutableList.of(
                        new InternalVisibilityConfig.Builder("VisibleType")
                                .setNotDisplayedBySystem(true)
                                .build(),
                        new InternalVisibilityConfig.Builder("PrivateType")
                                .setNotDisplayedBySystem(true)
                                .build()),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/false,
                /*version=*/1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        GetSchemaResponse getResponse = mAppSearchImpl.getSchema(
                "package",
                "database",
                new CallerAccess(/*callingPackageName=*/
                        "com.android.appsearch.fake.package"),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).containsExactly(schemas.get(0));
        assertThat(getResponse.getSchemaTypesNotDisplayedBySystem()).containsExactly("VisibleType");
        assertThat(getResponse.getVersion()).isEqualTo(1);
    }

    @Test
    public void testGetSchema_global_publicAcl() throws Exception {
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("PublicTypeA").build(),
                new AppSearchSchema.Builder("PublicTypeB").build(),
                new AppSearchSchema.Builder("PublicTypeC").build());

        PackageIdentifier pkgA = new PackageIdentifier("A", new byte[32]);
        PackageIdentifier pkgB = new PackageIdentifier("B", new byte[32]);
        PackageIdentifier pkgC = new PackageIdentifier("C", new byte[32]);

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();

        // Package A is visible to package B & C, package B is visible to package C (based on
        // canPackageQuery, which we are mocking).
        Map<String, Set<String>> packageCanSee = ImmutableMap.of(
                "A", ImmutableSet.of("A"),
                "B", ImmutableSet.of("A", "B"),
                "C", ImmutableSet.of("A", "B", "C"));
        final VisibilityChecker publicAclMockChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                InternalVisibilityConfig param = visibilityStore.getVisibility(prefixedSchema);
                return packageCanSee.get(callerAccess.getCallingPackageName())
                        .contains(param.getVisibilityConfig().getPubliclyVisibleTargetPackage()
                                .getPackageName());
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };

        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(publicAclMockChecker).build(),
                ALWAYS_OPTIMIZE);

        List<InternalVisibilityConfig> visibilityConfigs = ImmutableList.of(
                new InternalVisibilityConfig.Builder("PublicTypeA")
                        .setPubliclyVisibleTargetPackage(pkgA).build(),
                new InternalVisibilityConfig.Builder("PublicTypeB")
                        .setPubliclyVisibleTargetPackage(pkgB).build(),
                new InternalVisibilityConfig.Builder("PublicTypeC")
                        .setPubliclyVisibleTargetPackage(pkgC).build());

        // Add the three schema types, each with their own publicly visible target package.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                visibilityConfigs,
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/true,
                /*version=*/1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Verify access to schemas based on calling package
        GetSchemaResponse getResponse = mAppSearchImpl.getSchema(
                "package",
                "database",
                new CallerAccess(pkgA.getPackageName()),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).containsExactly(schemas.get(0));
        assertThat(getResponse.getPubliclyVisibleSchemas()).containsKey("PublicTypeA");

        getResponse = mAppSearchImpl.getSchema(
                "package",
                "database",
                new CallerAccess(pkgB.getPackageName()),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).containsExactly(schemas.get(0), schemas.get(1));
        assertThat(getResponse.getPubliclyVisibleSchemas()).containsKey("PublicTypeA");
        assertThat(getResponse.getPubliclyVisibleSchemas()).containsKey("PublicTypeB");

        getResponse = mAppSearchImpl.getSchema(
                "package",
                "database",
                new CallerAccess(pkgC.getPackageName()),
                /*callStatsBuilder=*/null);
        assertThat(getResponse.getSchemas()).containsExactlyElementsIn(schemas);
        assertThat(getResponse.getPubliclyVisibleSchemas()).containsKey("PublicTypeA");
        assertThat(getResponse.getPubliclyVisibleSchemas()).containsKey("PublicTypeB");
        assertThat(getResponse.getPubliclyVisibleSchemas()).containsKey("PublicTypeC");
    }

    @Test
    public void testGetSchema_global_publicAcl_removal() throws Exception {
        // This test to ensure the proper documents are created through setSchema, then removed
        // when setSchema is called again
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("PublicTypeA").build(),
                new AppSearchSchema.Builder("PublicTypeB").build(),
                new AppSearchSchema.Builder("PublicTypeC").build());

        PackageIdentifier pkgA = new PackageIdentifier("A", new byte[32]);
        PackageIdentifier pkgB = new PackageIdentifier("B", new byte[32]);
        PackageIdentifier pkgC = new PackageIdentifier("C", new byte[32]);

        // Create a new mAppSearchImpl with a mock Visibility Checker
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();

        // Package A is visible to package B & C, package B is visible to package C (based on
        // canPackageQuery, which we are mocking).
        Map<String, Set<String>> packageCanSee = ImmutableMap.of(
                "A", ImmutableSet.of("A"),
                "B", ImmutableSet.of("A", "B"),
                "C", ImmutableSet.of("A", "B", "C"));
        final VisibilityChecker publicAclMockChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                InternalVisibilityConfig param = visibilityStore.getVisibility(prefixedSchema);
                return packageCanSee.get(callerAccess.getCallingPackageName())
                        .contains(param.getVisibilityConfig()
                                .getPubliclyVisibleTargetPackage().getPackageName());
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };

        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(publicAclMockChecker).build(),
                ALWAYS_OPTIMIZE);

        List<InternalVisibilityConfig> visibilityConfigs = ImmutableList.of(
                new InternalVisibilityConfig.Builder("PublicTypeA")
                        .setPubliclyVisibleTargetPackage(pkgA).build(),
                new InternalVisibilityConfig.Builder("PublicTypeB")
                        .setPubliclyVisibleTargetPackage(pkgB).build(),
                new InternalVisibilityConfig.Builder("PublicTypeC")
                        .setPubliclyVisibleTargetPackage(pkgC).build());

        // Add two schema types that are not displayed by the system.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                visibilityConfigs,
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/true,
                /*version=*/1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Now check for documents
        GenericDocument visibilityOverlayA = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                DOCUMENT_ANDROID_V_OVERLAY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                "package$database/PublicTypeA",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        GenericDocument visibilityOverlayB = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                DOCUMENT_ANDROID_V_OVERLAY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                "package$database/PublicTypeB",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);
        GenericDocument visibilityOverlayC = mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME,
                DOCUMENT_ANDROID_V_OVERLAY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                "package$database/PublicTypeC",
                Collections.emptyMap(),
                /*callStatsBuilder=*/null);

        AndroidVOverlayProto overlayProtoA = AndroidVOverlayProto.newBuilder()
                .setVisibilityConfig(VisibilityConfigProto.newBuilder()
                        .setPubliclyVisibleTargetPackage(PackageIdentifierProto.newBuilder()
                                .setPackageName("A")
                                .setPackageSha256Cert(ByteString.copyFrom(new byte[32])).build())
                        .build())
                .build();
        AndroidVOverlayProto overlayProtoB = AndroidVOverlayProto.newBuilder()
                .setVisibilityConfig(VisibilityConfigProto.newBuilder()
                        .setPubliclyVisibleTargetPackage(PackageIdentifierProto.newBuilder()
                                .setPackageName("B")
                                .setPackageSha256Cert(ByteString.copyFrom(new byte[32])).build())
                        .build())
                .build();
        AndroidVOverlayProto overlayProtoC = AndroidVOverlayProto.newBuilder()
                .setVisibilityConfig(VisibilityConfigProto.newBuilder()
                        .setPubliclyVisibleTargetPackage(PackageIdentifierProto.newBuilder()
                                .setPackageName("C")
                                .setPackageSha256Cert(ByteString.copyFrom(new byte[32])).build())
                        .build())
                .build();

        assertThat(visibilityOverlayA.getPropertyBytes("visibilityProtoSerializeProperty"))
                .isEqualTo(overlayProtoA.toByteArray());
        assertThat(visibilityOverlayB.getPropertyBytes("visibilityProtoSerializeProperty"))
                .isEqualTo(overlayProtoB.toByteArray());
        assertThat(visibilityOverlayC.getPropertyBytes("visibilityProtoSerializeProperty"))
                .isEqualTo(overlayProtoC.toByteArray());

        // now undo the "public" setting
        visibilityConfigs = ImmutableList.of(
                new InternalVisibilityConfig.Builder("PublicTypeA").build(),
                new InternalVisibilityConfig.Builder("PublicTypeB").build(),
                new InternalVisibilityConfig.Builder("PublicTypeC").build());

        InternalSetSchemaResponse internalSetSchemaResponseRemoved = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                visibilityConfigs,
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/true,
                /*version=*/1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */null,
                /*callStatsBuilder=*/null);
        assertThat(internalSetSchemaResponseRemoved.isSuccess()).isTrue();

        // Now check for documents again
        Exception e = assertThrows(AppSearchException.class, () -> mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME, DOCUMENT_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                "package$database/PublicTypeA", Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e.getMessage()).endsWith("not found.");
        e = assertThrows(AppSearchException.class, () -> mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME, DOCUMENT_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                "package$database/PublicTypeB", Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e.getMessage()).endsWith("not found.");
        e = assertThrows(AppSearchException.class, () -> mAppSearchImpl.getDocument(
                VISIBILITY_PACKAGE_NAME, DOCUMENT_VISIBILITY_DATABASE_NAME,
                VisibilityToDocumentConverter.ANDROID_V_OVERLAY_NAMESPACE,
                "package$database/PublicTypeC", Collections.emptyMap(),
                /*callStatsBuilder=*/null));
        assertThat(e.getMessage()).endsWith("not found.");
    }

    @Test
    public void testDispatchObserver_samePackage_noVisStore_accept() throws Exception {
        // Add a schema type
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Insert a valid doc
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build(),
                /*sendChangeNotifications=*/ true,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Dispatch notifications
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).containsExactly(
                new DocumentChangeInfo(
                        mContext.getPackageName(),
                        "database1",
                        "namespace1",
                        "Type1",
                        ImmutableSet.of("id1")));
    }

    @Test
    public void testDispatchObserver_samePackage_withVisStore_accept() throws Exception {
        // Make a visibility checker that rejects everything
        final VisibilityChecker rejectChecker = createMockVisibilityChecker(false);
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(rejectChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add a schema type
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Insert a valid doc
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build(),
                /*sendChangeNotifications=*/ true,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Dispatch notifications
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).containsExactly(
                new DocumentChangeInfo(
                        mContext.getPackageName(),
                        "database1",
                        "namespace1",
                        "Type1",
                        ImmutableSet.of("id1")));
    }

    @Test
    public void testDispatchObserver_differentPackage_noVisStore_reject() throws Exception {
        // Add a schema type
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer from a simulated different package
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/
                        "com.fake.Listening.package"),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Insert a valid doc
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build(),
                /*sendChangeNotifications=*/ true,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Dispatch notifications
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testDispatchObserver_differentPackage_withVisStore_accept() throws Exception {
        final String fakeListeningPackage = "com.fake.listening.package";

        // Make a visibility checker that allows only fakeListeningPackage.
        final VisibilityChecker visibilityChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                return callerAccess.getCallingPackageName().equals(fakeListeningPackage);
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(visibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add a schema type
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakeListeningPackage),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Insert a valid doc
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build(),
                /*sendChangeNotifications=*/ true,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Dispatch notifications
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).containsExactly(
                new DocumentChangeInfo(
                        mContext.getPackageName(),
                        "database1",
                        "namespace1",
                        "Type1",
                        ImmutableSet.of("id1")));
    }

    @Test
    public void testDispatchObserver_differentPackage_withVisStore_reject() throws Exception {
        final String fakeListeningPackage = "com.fake.Listening.package";

        // Make a visibility checker that rejects everything.
        final VisibilityChecker rejectChecker = createMockVisibilityChecker(false);
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(rejectChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add a schema type
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakeListeningPackage),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Insert a doc
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.putDocument(
                mContext.getPackageName(),
                "database1",
                new GenericDocument.Builder<>("namespace1", "id1", "Type1").build(),
                /*sendChangeNotifications=*/ true,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Dispatch notifications
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_added() throws Exception {
        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Add a schema type
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Dispatch notifications
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(),
                        "database1",
                        ImmutableSet.of("Type1")));
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Add two more schema types without touching the existing one
        observer.clear();
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2").build(),
                        new AppSearchSchema.Builder("Type3").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Dispatch notifications
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2", "Type3")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_removed() throws Exception {
        // Add a schema type
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Remove Type2
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type1").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(),
                        "database1",
                        ImmutableSet.of("Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_contents() throws Exception {
        // Add a schema
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Update the schema, but don't make any actual changes
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Now update the schema again, but this time actually make a change (cardinality of the
        // property)
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 2,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_contents_skipBySpec() throws Exception {
        // Add a schema
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                        .build())
                                .build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer that only listens for Type2
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                /*listeningPackageAccess=*/mSelfCallerAccess,
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().addFilterSchemas("Type2").build(),
                MoreExecutors.directExecutor(),
                observer);

        // Update both types of the schema (changed cardinalities)
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                        .build())
                                .build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_visibilityOnly() throws Exception {
        final String fakeListeningPackage = "com.fake.listening.package";

        // Make a fake visibility checker that actually looks at visibility store
        final VisibilityChecker visibilityChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                if (!callerAccess.getCallingPackageName().equals(fakeListeningPackage)) {
                    return false;
                }

                for (PackageIdentifier packageIdentifier :
                        visibilityStore.getVisibility(prefixedSchema)
                                .getVisibilityConfig().getAllowedPackages()) {
                    if (packageIdentifier.getPackageName().equals(fakeListeningPackage)) {
                        return true;
                    }
                }
                return false;
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(visibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakeListeningPackage),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Add a schema where both types are visible to the fake package.
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("Type1").build(),
                new AppSearchSchema.Builder("Type2").build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                schemas,
                /*visibilityConfigs=*/ ImmutableList.of(
                        new InternalVisibilityConfig.Builder("Type1")
                                .addVisibleToPackage(
                                        new PackageIdentifier(fakeListeningPackage, new byte[0]))
                                .build(),
                        new InternalVisibilityConfig.Builder("Type2")
                                .addVisibleToPackage(
                                        new PackageIdentifier(fakeListeningPackage, new byte[0]))
                                .build()),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Notifications of addition should now be dispatched
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type1", "Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
        observer.clear();

        // Update schema, keeping the types identical but denying visibility to type2
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                schemas,
                /*visibilityConfigs=*/ ImmutableList.of(
                        new InternalVisibilityConfig.Builder("Type1")
                                .addVisibleToPackage(
                                        new PackageIdentifier(fakeListeningPackage, new byte[0]))
                                .build(),
                        new InternalVisibilityConfig.Builder("Type2").build()
                ),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications. This should look like a deletion of Type2.
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
        observer.clear();

        // Now update Type2 and make sure no further notification is received.
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ ImmutableList.of(
                        new InternalVisibilityConfig.Builder("Type1")
                                .addVisibleToPackage(
                                        new PackageIdentifier(fakeListeningPackage, new byte[0]))
                                .build(),
                        new InternalVisibilityConfig.Builder("Type2").build()),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Grant visibility to Type2 again and make sure it appears
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ImmutableList.of(
                        new InternalVisibilityConfig.Builder("Type1")
                                .addVisibleToPackage(
                                        new PackageIdentifier(fakeListeningPackage, new byte[0]))
                                .build(),
                        new InternalVisibilityConfig.Builder("Type2")
                                .addVisibleToPackage(
                                        new PackageIdentifier(fakeListeningPackage, new byte[0]))
                                .build()),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications. This should look like a creation of Type2.
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_visibilityAndContents() throws Exception {
        final String fakeListeningPackage = "com.fake.listening.package";

        // Make a visibility checker that allows fakeListeningPackage access only to Type2.
        final VisibilityChecker visibilityChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                return callerAccess.getCallingPackageName().equals(fakeListeningPackage)
                        && prefixedSchema.endsWith("Type2");
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(visibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add a schema.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                        .build())
                                .build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakeListeningPackage),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Update both types of the schema (changed cardinalities)
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                        .build())
                                .build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(new AppSearchSchema.BooleanPropertyConfig.Builder(
                                        "booleanProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                        .build())
                                .build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_partialVisibility_removed() throws Exception {
        final String fakeListeningPackage = "com.fake.listening.package";

        // Make a visibility checker that allows fakeListeningPackage access only to Type2.
        final VisibilityChecker visibilityChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                return callerAccess.getCallingPackageName().equals(fakeListeningPackage)
                        && prefixedSchema.endsWith("Type2");
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(visibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add a schema.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakeListeningPackage),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Remove Type1
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(new AppSearchSchema.Builder("Type2").build()),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications. Nothing should appear since Type1 is not visible to us.
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Now remove Type2. This should cause a notification.
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_multipleObservers() throws Exception {
        // Create two fake packages. One can access Type1, one can access Type2, they both can
        // access Type3, and no one can access Type4.
        final String fakePackage1 = "com.fake.listening.package1";

        final String fakePackage2 = "com.fake.listening.package2";

        final VisibilityChecker visibilityChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(@NonNull CallerAccess callerAccess,
                    @NonNull String packageName, @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                if (prefixedSchema.endsWith("Type1")) {
                    return callerAccess.getCallingPackageName().equals(fakePackage1);
                } else if (prefixedSchema.endsWith("Type2")) {
                    return callerAccess.getCallingPackageName().equals(fakePackage2);
                } else if (prefixedSchema.endsWith("Type3")) {
                    return false;
                } else if (prefixedSchema.endsWith("Type4")) {
                    return true;
                } else {
                    throw new IllegalArgumentException(prefixedSchema);
                }
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };
        mAppSearchImpl.close();
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()
                ),
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(visibilityChecker).build(),
                ALWAYS_OPTIMIZE);

        // Add a schema.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1").build(),
                        new AppSearchSchema.Builder("Type2").build(),
                        new AppSearchSchema.Builder("Type3").build(),
                        new AppSearchSchema.Builder("Type4").build()
                ),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register three observers: one in each package, and another in package1 with a filter.
        TestObserverCallback observerPkg1NoFilter = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakePackage1),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observerPkg1NoFilter);

        TestObserverCallback observerPkg2NoFilter = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakePackage2),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observerPkg2NoFilter);

        TestObserverCallback observerPkg1FilterType4 = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/fakePackage1),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().addFilterSchemas("Type4").build(),
                MoreExecutors.directExecutor(),
                observerPkg1FilterType4);

        // Remove everything
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Dispatch notifications.
        mAppSearchImpl.dispatchAndClearChangeNotifications();

        // observerPkg1NoFilter should see Type1 and Type4 vanish.
        // observerPkg2NoFilter should see Type2 and Type4 vanish.
        // observerPkg2WithFilter should see Type4 vanish.
        assertThat(observerPkg1NoFilter.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type1", "Type4"))
        );
        assertThat(observerPkg1NoFilter.getDocumentChanges()).isEmpty();

        assertThat(observerPkg2NoFilter.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type2", "Type4"))
        );
        assertThat(observerPkg2NoFilter.getDocumentChanges()).isEmpty();

        assertThat(observerPkg1FilterType4.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type4"))
        );
        assertThat(observerPkg1FilterType4.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testAddObserver_schemaChange_noChangeIfIncompatible() throws Exception {
        // Add a schema with two types.
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                ImmutableList.of(
                        new AppSearchSchema.Builder("Type1")
                                .addProperty(
                                        new AppSearchSchema.StringPropertyConfig.Builder("strProp")
                                                .setCardinality(
                                                        AppSearchSchema.PropertyConfig
                                                                .CARDINALITY_OPTIONAL)
                                                .build()
                                ).build(),
                        new AppSearchSchema.Builder("Type2")
                                .addProperty(
                                        new AppSearchSchema.StringPropertyConfig.Builder("strProp")
                                                .setCardinality(
                                                        AppSearchSchema.PropertyConfig
                                                                .CARDINALITY_OPTIONAL)
                                                .build()
                                ).build()
                ),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 1,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Register an observer
        TestObserverCallback observer = new TestObserverCallback();
        mAppSearchImpl.registerObserverCallback(
                new CallerAccess(/*callingPackageName=*/mContext.getPackageName()),
                /*targetPackageName=*/mContext.getPackageName(),
                new ObserverSpec.Builder().build(),
                MoreExecutors.directExecutor(),
                observer);

        // Update schema to try to make an incompatible change to Type1, and a compatible change to
        // Type2.
        List<AppSearchSchema> updatedSchemaTypes = ImmutableList.of(
                new AppSearchSchema.Builder("Type1")
                        .addProperty(
                                new AppSearchSchema.StringPropertyConfig.Builder("strProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                        .build()
                        ).build(),
                new AppSearchSchema.Builder("Type2")
                        .addProperty(
                                new AppSearchSchema.StringPropertyConfig.Builder("strProp")
                                        .setCardinality(
                                                AppSearchSchema.PropertyConfig.CARDINALITY_REPEATED)
                                        .build()
                        ).build()
        );
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                updatedSchemaTypes,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 2,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isFalse();
        SetSchemaResponse setSchemaResponse = internalSetSchemaResponse.getSetSchemaResponse();
        assertThat(setSchemaResponse.getDeletedTypes()).isEmpty();
        assertThat(setSchemaResponse.getIncompatibleTypes()).containsExactly("Type1");

        // Dispatch notifications. Nothing should appear since the schema was incompatible and has
        // not changed.
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();

        // Now force apply the schemas Type2. This should cause a notification.
        internalSetSchemaResponse = mAppSearchImpl.setSchema(
                mContext.getPackageName(),
                "database1",
                updatedSchemaTypes,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ true,
                /*version=*/ 3,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*calLStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(observer.getSchemaChanges()).isEmpty();
        assertThat(observer.getDocumentChanges()).isEmpty();
        mAppSearchImpl.dispatchAndClearChangeNotifications();
        assertThat(observer.getSchemaChanges()).containsExactly(
                new SchemaChangeInfo(
                        mContext.getPackageName(), "database1", ImmutableSet.of("Type1", "Type2")));
        assertThat(observer.getDocumentChanges()).isEmpty();
    }

    @Test
    public void testProvideIcingInstance_setSchema() throws Exception {
        SchemaTypeConfigProto additionalConfigProto = SchemaTypeConfigProto.newBuilder()
                .setSchemaType("nopackage$nodatabase/notype")
                .setDescription("From modified icing instance")
                .setVersion(0).build();
        IcingSearchEngineInterface modifiedIcingInstance = new IcingSearchEngine(
                mUnlimitedConfig.toIcingSearchEngineOptions(
                        mAppSearchDir.getAbsolutePath(), /* isVmEnabled= */ true)) {
            @Override
            public GetSchemaResultProto getSchema() {
                GetSchemaResultProto.Builder resultBuilder = super.getSchema().toBuilder();
                resultBuilder.setSchema(
                        resultBuilder.getSchema().toBuilder().addTypes(additionalConfigProto));
                return resultBuilder.build();
            }
        };
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                 new AppSearchUserPlugins.Builder()
                        .setIcingSearchEngine(modifiedIcingInstance).build(),
                ALWAYS_OPTIMIZE);
        List<SchemaTypeConfigProto> existingSchemas =
                mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList();

        List<AppSearchSchema> schemas =
                Collections.singletonList(new AppSearchSchema.Builder("Email").build());
        // Set schema Email to AppSearch database1
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Create expected schemaType proto.
        SchemaProto expectedProto = SchemaProto.newBuilder()
                .addTypes(
                        SchemaTypeConfigProto.newBuilder()
                                .setSchemaType("package$database1/Email")
                                .setDatabase("package$database1/")
                                .setDescription("")
                                .setVersion(0))
                .build();

        List<SchemaTypeConfigProto> expectedTypes = new ArrayList<>();
        expectedTypes.addAll(existingSchemas);
        expectedTypes.addAll(expectedProto.getTypesList());
        assertThat(mAppSearchImpl.getSchemaProtoLocked(/*callStatsBuilder=*/ null).getTypesList())
                .containsExactlyElementsIn(expectedTypes);
    }

    @Test
    public void testBatchGetDocumentsWithEmptyIdList() throws Exception {
        AppSearchBatchResult<String, GenericDocument> batchGetResult =
                mAppSearchImpl.batchGetDocuments(
                        "packageName",
                        "dbName",
                        new GetByDocumentIdRequest.Builder("namespace").build(),
                        /*callerAccess=*/ null,
                        /*callStatsBuilder=*/null);

        assertThat(batchGetResult.getAll()).isEmpty();
    }

    @Test
    public void testClearAndDestroy() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /*callStatsBuilder=*/ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add a large document
        GenericDocument doc1 =
                new GenericDocument.Builder<>("namespace", "id1", "Type")
                        .setPropertyString("body", "foo")
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                doc1,
                /*sendChangeNotifications=*/ false,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Sanity check that mAppSearchDir exists.
        assertThat(mAppSearchDir.exists()).isTrue();

        // Call clearAndDestroy.
        mAppSearchImpl.clearAndDestroy();

        // mAppSearchDir does not exist afterwards.
        assertThat(mAppSearchDir.exists()).isFalse();

        // Requests should be rejected afterwards.
        GenericDocument doc2 =
                new GenericDocument.Builder<>("namespace", "id2", "Type")
                        .setPropertyString("body", "bar")
                        .build();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> mAppSearchImpl.putDocument(
                        "package",
                        "database",
                        doc2,
                        /*sendChangeNotifications=*/ false,
                        /*logger=*/ null,
                        /*callStatsBuilder=*/ null));
        assertThat(e).hasMessageThat().contains("Trying to use a closed AppSearchImpl instance");
    }

    @Test
    public void testClearAndDestroy_shouldRevokeFileDescriptor() throws Exception {
        mAppSearchImpl.close();
        // Initialize AppSearch with revocable file descriptor store.
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");

        try (ParcelFileDescriptor writePfd =
                     mAppSearchImpl.openWriteBlob("package", "db1", handle,
                             /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                             /*callStatsBuilder=*/null)) {
            // Can write data.
            try (FileOutputStream outputStream =
                         new FileOutputStream(writePfd.getFileDescriptor())) {
                outputStream.write(data);
            }
            // clearAndDestroy will revoke all sent fds.
            mAppSearchImpl.clearAndDestroy();
            assertThrows(IOException.class, () -> {
                try (FileOutputStream outputStream =
                             new FileOutputStream(writePfd.getFileDescriptor())) {
                    outputStream.write(data);
                }
            });
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testPutDocument_verifyAccount() throws Exception {
        // Setup: set a schema with account property.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();

        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // There is no account in the system.
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put a document with account property, should fail.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();

        AppSearchException e = assertThrows(AppSearchException.class,
                () ->  mAppSearchImpl.putDocument(
                        "package",
                        "database",
                        document,
                        /* sendChangeNotifications= */ false,
                        /* logger= */ null,
                        /* callStatsBuilder= */ null));
        assertThat(e.getMessage()).containsMatch("The account at 0 of account doesn't exist");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testBatchPutDocument_verifyAccount() throws Exception {
        // Setup: set a schema with account property.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();

        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // There is no account in the system.
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put 2 documents with nonExist account, should fail
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace", "id1", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();

        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package",
                "database",
                ImmutableList.of(document1, document2),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                /* logger= */ null,
                PersistType.Code.LITE,
                /* callStatsBuilder= */ null);
        AppSearchBatchResult<String, InternalPutDocumentResponse> batchResult =
                resultBuilder.build();
        AppSearchResult<?> result1 = batchResult.getAll().get("id1");
        assertFalse(result1.isSuccess());
        assertThat(result1.getErrorMessage()).containsMatch(
                "The account at 0 of account doesn't exist");
        AppSearchResult<?> result2 = batchResult.getAll().get("id2");
        assertFalse(result2.isSuccess());
        assertThat(result2.getErrorMessage()).containsMatch(
                "The account at 0 of account doesn't exist");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testWipeoutAccount_remove() throws Exception {
        // Setup: set a schema with account property and create an account.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();

        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                       ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        Account account = new Account("accountName", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(account),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put a document with account property, should pass.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                .build())
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Verify the document exists
        GenericDocument outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document);

        // Remove account, the document should be removed
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testWipeoutAccount_removeByAccountName_whenAccountIdIsMissing() throws Exception {
        // Setup: set a schema with account property and create an account.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();

        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        Account account = new Account("accountName", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(account),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put a document with account property that only has AccountName and AccountType,
        // but NO AccountId.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Verify the document exists
        GenericDocument outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document);

        // Remove account. Because accountId was missing in the document, removal must fall back
        // to matching by accountName. In the old buggy code, this would query by accountId
        // and fail to remove the document.
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");
        assertThat(e.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testWipeoutAccount_removeSpecialAccountName() throws Exception {
        // Setup: set a schema with account property and create an account.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setIndexingType(
                                AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                        .setTokenizerType(
                                AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                        .build())
                .build();

        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Create an account with accountName contains special characters
        Account account = new Account("OR e", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(account),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put a document with account property, should pass.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace", "id1", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("OR e")
                                        .build())
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // put another document
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "Email")
                        .setPropertyString("body", "e")
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Verify the document exists
        GenericDocument outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id1",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document1);
        outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id2",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document2);

        // Remove account, the document1 should be removed, but document2 should remain.
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id1",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");
        outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id2",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document2);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testWipeoutAccount_rename() throws Exception {
        // Setup: set a schema with account property and create an account.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();

        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        Account account = new Account("accountName", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(account),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put a document with account property, should pass.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Verify the document exists
        GenericDocument outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document);

        // Rename account, the document should remain.
        Account renamedAccount = new Account("rename", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(renamedAccount),
                ImmutableMap.of(account, renamedAccount));
        outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document);

        // Remove renamed account, the document should be removed.
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testWipeoutAccount_batchPutDocument() throws Exception {
        // Setup: set a schema with account property.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();

        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Add an account to AppSearch
        Account account = new Account("accountName", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(account),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put 2 documents with account property, should pass.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace", "id1", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();
        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> resultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package",
                "database",
                ImmutableList.of(document1, document2),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                resultBuilder,
                /*sendChangeNotifications=*/ false,
                /* logger= */ null,
                PersistType.Code.LITE,
                /* callStatsBuilder= */ null);
        AppSearchBatchResult<String, InternalPutDocumentResponse> batchResult =
                resultBuilder.build();
        assertThat(batchResult.getSuccesses().keySet()).containsExactly("id1", "id2");

        // Verify the documents exists
        GenericDocument outDocument1 = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id1",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument1).isEqualTo(document1);
        GenericDocument outDocument2 = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id2",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument2).isEqualTo(document2);

        // Remove account, documents should be removed.
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());

        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id1",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");

        e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id2",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testWipeoutAccount_persistToDisk() throws Exception {
        // Setup: set a schema with account property and create an account.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        Account account = new Account("accountName", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(account),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put a document with account property
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        // Persist to disk, the account store should also persist.
        mAppSearchImpl.persistToDisk("package",
                BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.FULL,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Create new AppSearchImpl instance
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);
        GenericDocument outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document);

        // remove account should remove the reference document
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testSetAccountProperty_persistToDisk() throws Exception {
        // Setup: set a schema with account property and create an account.
        AppSearchSchema email = new AppSearchSchema.Builder("Email")
                .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                        AppSearchAccount.SCHEMA_TYPE)
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setShouldIndexNestedProperties(true)
                        .build())
                .build();
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(email, AppSearchAccount.SCHEMA),
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of("Email",
                                ImmutableSet.of("account")),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Persist to disk, the account property paths should also persist.
        mAppSearchImpl.persistToDisk("package",
                BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.FULL,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        // Create new AppSearchImpl instance
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                mUnlimitedConfig,
                AppSearchUserPlugins.EMPTY,
                ALWAYS_OPTIMIZE);

        // Create an account in System
        Account account = new Account("accountName", "accountType");
        mAppSearchImpl.updateAccountStore(ImmutableSet.of(account),
                /*renamedAccounts=*/ImmutableMap.of());

        // Put a document with account property
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id", "Email")
                        .setPropertyDocument("account",
                                new AppSearchAccount.Builder("namespace", "account1")
                                        .setAccountId("accountId")
                                        .setAccountType("accountType")
                                        .setAccountName("accountName")
                                        .build())
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Verify the document exists
        GenericDocument outDocument = mAppSearchImpl.getDocument(
                "package",
                "database",
                "namespace",
                "id",
                /*typePropertyPaths=*/ Collections.emptyMap(),
                /*callStatsBuilder=*/ null);
        assertThat(outDocument).isEqualTo(document);

        // remove account should remove the reference document
        mAppSearchImpl.updateAccountStore(/*allExistingAccounts=*/ImmutableSet.of(),
                /*renamedAccounts=*/ImmutableMap.of());
        AppSearchException e = assertThrows(AppSearchException.class,
                () -> mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "id",
                        /*typePropertyPaths=*/ Collections.emptyMap(),
                        /*callStatsBuilder=*/ null));
        assertThat(e.getMessage()).endsWith("not found.");
    }

    @Test
    public void testNeedsPersistType_unknownTypeForInitializationWithoutRecovery()
            throws Exception {
        // Set schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(
                        new AppSearchSchema.Builder("Type")
                                .addProperty(
                                        new AppSearchSchema.StringPropertyConfig.Builder("body")
                                                .setCardinality(
                                                        AppSearchSchema.PropertyConfig
                                                                .CARDINALITY_OPTIONAL)
                                                .setIndexingType(
                                                        AppSearchSchema.StringPropertyConfig
                                                                .INDEXING_TYPE_NONE)
                                                .setTokenizerType(
                                                        AppSearchSchema.StringPropertyConfig
                                                                .TOKENIZER_TYPE_NONE)
                                                .build())
                                .build());
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        schemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Put a document. Need persistToDisk.
        GenericDocument document =
                new GenericDocument.Builder<>("namespace", "id", "Type")
                        .setPropertyString("body", "foo bar baz")
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Call persistToDisk.
        mAppSearchImpl.persistToDisk(
                "package",
                BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.RECOVERY_PROOF,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Re-initialize the instance again.
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl anotherAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setInitStatsBuilder(initStatsBuilder).build(),
                        ALWAYS_OPTIMIZE);
        // Sanity check for initStats.
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeSchemaStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeDocumentStoreDataStatus())
                .isEqualTo(InitializeStats.DOCUMENT_STORE_DATA_STATUS_NO_DATA_LOSS);
        assertThat(initStats.getNativeDocumentStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIntegerIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeQualifiedIdJoinIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeEmbeddingIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);

        assertThat(anotherAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testNeedsPersistType_desiredTypeForInitializationWithRecovery() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas =
                Collections.singletonList(
                        new AppSearchSchema.Builder("Type")
                                .addProperty(
                                        new AppSearchSchema.StringPropertyConfig.Builder("body")
                                                .setCardinality(
                                                        AppSearchSchema.PropertyConfig
                                                                .CARDINALITY_OPTIONAL)
                                                .setIndexingType(
                                                        AppSearchSchema.StringPropertyConfig
                                                                .INDEXING_TYPE_EXACT_TERMS)
                                                .setTokenizerType(
                                                        AppSearchSchema.StringPropertyConfig
                                                                .TOKENIZER_TYPE_PLAIN)
                                                .build())
                                .build());
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        schemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Put a document.
        GenericDocument document1 =
                new GenericDocument.Builder<>("namespace", "id1", "Type")
                        .setPropertyString("body", "foo bar baz")
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Call persistToDisk.
        mAppSearchImpl.persistToDisk(
                "package",
                BaseStats.CALL_TYPE_PUT_DOCUMENT,
                PersistType.Code.RECOVERY_PROOF,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Put another document without calling persistToDisk.
        GenericDocument document2 =
                new GenericDocument.Builder<>("namespace", "id2", "Type")
                        .setPropertyString("body", "hello world")
                        .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // Re-initialize the instance again with dirty state. Recovery should be done and
        // needPersistToDisk should be set to true
        InitializeStats.Builder initStatsBuilder = new InitializeStats.Builder();
        AppSearchImpl anotherAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        mUnlimitedConfig,
                        new AppSearchUserPlugins.Builder()
                                .setInitStatsBuilder(initStatsBuilder).build(),
                        ALWAYS_OPTIMIZE);
        // Sanity check for initStats.
        InitializeStats initStats = initStatsBuilder.build();
        assertThat(initStats.getNativeSchemaStoreRecoveryCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_NONE);
        assertThat(initStats.getNativeIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);
        assertThat(initStats.getNativeIntegerIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);
        assertThat(initStats.getNativeQualifiedIdJoinIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);
        assertThat(initStats.getNativeEmbeddingIndexRestorationCause())
                .isEqualTo(InitializeStats.RECOVERY_CAUSE_IO_ERROR);

        assertThat(anotherAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING)
    public void testNeedsPersistType_defaultTypeForNewSetSchema_flagDisabled() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING)
    public void testNeedsPersistType_unknownTypeForNewSetSchema_flagEnabled() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // New schema does not require flush.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testNeedsPersistType_desiredTypeForDeletedSetSchemaWithDocsDeleted()
            throws Exception {
        // This test should pass regardless of FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING.
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse1 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse1.isSuccess()).isTrue();
        // Put a document.
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "Type")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
        // Sanity check that the type is reset.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Delete the schema by calling SetSchema with empty list. Since an incompatible document
        // was deleted, persistToDisk is required after deleting the schema.
        InternalSetSchemaResponse internalSetSchemaResponse2 = mAppSearchImpl.setSchema(
                "package",
                "database",
                /* schemas= */ Collections.emptyList(),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ true,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse2.isSuccess()).isTrue();
        assertThat(internalSetSchemaResponse2.getSetSchemaResponse().getDeletedTypes()).hasSize(1);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING)
    public void testNeedsPersistType_unknownTypeForDeletedSetSchemaWithNoDocsDeleted()
            throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse1 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse1.isSuccess()).isTrue();
        // New schema does not require flush.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Delete the schema by calling SetSchema with empty list. Since there was no incompatible
        // document, persistToDisk is not required after deleting the schema.
        InternalSetSchemaResponse internalSetSchemaResponse2 = mAppSearchImpl.setSchema(
                "package",
                "database",
                /* schemas= */ Collections.emptyList(),
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ true,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse2.isSuccess()).isTrue();
        assertThat(internalSetSchemaResponse2.getSetSchemaResponse().getDeletedTypes()).hasSize(1);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testNeedsPersistType_desiredTypeForIncompatibleSetSchemaWithDocsDeleted()
            throws Exception {
        // This test should pass regardless of FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING.
        // Set schema
        List<AppSearchSchema> schemas1 = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse1 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse1.isSuccess()).isTrue();
        // Put a document without the "body" property.
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "Type").build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
        // Sanity check that the type is reset.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Set schema again with incompatible changes (property cardinality OPTIONAL -> REQUIRED).
        // Since an incompatible document was deleted, persistToDisk is required after the
        // incompatible schema change.
        List<AppSearchSchema> schemas2 = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse2 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas2,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ true,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse2.isSuccess()).isTrue();
        assertThat(internalSetSchemaResponse2.getSetSchemaResponse().getIncompatibleTypes())
                .hasSize(1);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING)
    public void testNeedsPersistType_unknownTypeForIncompatibleSetSchemaWithNoDocsDeleted()
            throws Exception {
        // Set schema
        List<AppSearchSchema> schemas1 = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse1 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse1.isSuccess()).isTrue();
        // Put a document with the "body" property.
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "Type")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
        // Sanity check that the type is reset.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Set schema again with incompatible changes (property cardinality OPTIONAL -> REQUIRED).
        // Since the document was not deleted, persistToDisk is NOT required after the incompatible
        // schema change.
        List<AppSearchSchema> schemas2 = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_REQUIRED)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse2 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas2,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ true,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse2.isSuccess()).isTrue();
        assertThat(internalSetSchemaResponse2.getSetSchemaResponse().getIncompatibleTypes())
                .hasSize(1);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testNeedsPersistType_desiredTypeForIndexIncompatibleSetSchema() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas1 = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse1 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas1,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse1.isSuccess()).isTrue();

        // Put 1 document to trigger index rebuild for the next setSchema call.
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "Type")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

        // Sanity check that the type is reset.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Set schema again with index incompatible changes. Need persistToDisk.
        List<AppSearchSchema> schemas2 = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse2 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas2,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse2.isSuccess()).isTrue();
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);
    }

    @Test
    public void testNeedsPersistType_unknownTypeForSameSetSchema() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse1 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse1.isSuccess()).isTrue();
        if (Flags.enableUseNeedsPersistTypeFromIcing()) {
            // New schema does not require flush.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        } else {
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

            // Sanity check that the type is reset.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        }

        // Set the same schema again. No need persistToDisk.
        InternalSetSchemaResponse internalSetSchemaResponse2 = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse2.isSuccess()).isTrue();
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testNeedsPersistType_desiredTypeForSameSetSchemaWithVisibilityChange()
            throws Exception {
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalVisibilityConfig visibilityConfig =
                new InternalVisibilityConfig.Builder("Type")
                        .setNotDisplayedBySystem(true)
                        .addVisibleToPackage(new PackageIdentifier("pkgBar", new byte[32]))
                        .build();

        // Set schema without visibility config.
        InternalSetSchemaResponse internalSetSchemaResponse1 =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        schemas,
                        /*visibilityConfigs=*/ Collections.emptyList(),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* schemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse1.isSuccess()).isTrue();
        if (Flags.enableUseNeedsPersistTypeFromIcing()) {
            // New schema does not require flush.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        } else {
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

            // Sanity check that the type is reset.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        }

        // Set the same schema again with different visibility settings. Need persistToDisk.
        InternalSetSchemaResponse internalSetSchemaResponse2 =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        schemas,
                        Collections.singletonList(visibilityConfig),
                        /*accountPropertyPaths=*/ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* schemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse2.isSuccess()).isTrue();
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);
    }

    @Test
    public void testNeedsPersistType_defaultTypeAfterPut() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        if (Flags.enableUseNeedsPersistTypeFromIcing()) {
            // New schema does not require flush.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        } else {
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

            // Sanity check that the type is reset.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        }

        // Put a document. Need persistToDisk.
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "Type")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
    }

    @Test
    public void testNeedsPersistType_defaultTypeAfterRemove() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_NONE)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_NONE)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        if (Flags.enableUseNeedsPersistTypeFromIcing()) {
            // New schema does not require flush.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        } else {
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

            // Sanity check that the type is reset.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        }

        // Put a document. Need persistToDisk.
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "Type")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

        // Sanity check that the type is reset.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Remove a document. Need persistToDisk.
        mAppSearchImpl.remove(
                "package",
                "database",
                "namespace",
                "id",
                /* removeStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
    }

    @Test
    public void testNeedsPersistType_defaultTypeAfterRemoveByQuery() throws Exception {
        // Set schema
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        if (Flags.enableUseNeedsPersistTypeFromIcing()) {
            // New schema does not require flush.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        } else {
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

            // Sanity check that the type is reset.
            assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                    .isEqualTo(PersistType.Code.UNKNOWN);
        }

        // Put a document. Need persistToDisk.
        GenericDocument document = new GenericDocument.Builder<>("namespace", "id", "Type")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

        // Sanity check that the type is reset.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Remove by query. Need persistToDisk.
        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", /* queryExpression= */ "foo",
                new SearchSpec.Builder().addFilterNamespaces("namespace").setTermMatch(
                        SearchSpec.TERM_MATCH_PREFIX).build(), deletedIds,
                /* statsBuilder= */ null, /* callStatsBuilder= */null);
        assertThat(deletedIds).containsKey("namespace");
        assertThat(deletedIds.get("namespace")).containsExactly("id");
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
    }

    @Test
    public void testNeedsPersistType_defaultTypeAfterOpenWriteAndCommitBlob() throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);
        byte[] data = generateRandomBytes(20 * 1024); // 20 KiB
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                digest, "package", "db1", "ns");
        try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob(
                "package", "db1", handle,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* callStatsBuilder= */ null);
                OutputStream outputStream = new ParcelFileDescriptor
                        .AutoCloseOutputStream(writePfd)) {
            outputStream.write(data);
            outputStream.flush();
        }
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

        // Sanity check that the type is reset.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Commit blob. Need persistToDisk.
        mAppSearchImpl.commitBlob("package", "db1", handle,
                /* symmetricKey= */ null,
                /* aeadParams= */ null,
                /* ownerTag= */ null,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
    }

    @Test
    public void testNeedsPersistType_defaultValueAfterSetBlobVisibility()
            throws Exception {
        mAppSearchImpl = AppSearchImpl.create(
                mAppSearchDir,
                new AppSearchConfigImpl(new UnlimitedLimitConfig(),
                        new LocalStorageIcingOptionsConfig()),
                new AppSearchUserPlugins.Builder()
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig)).build(),
                ALWAYS_OPTIMIZE);

        SchemaVisibilityConfig visibleToConfig = new SchemaVisibilityConfig.Builder()
                .addAllowedPackage(new PackageIdentifier("pkgBar", new byte[32]))
                .addRequiredPermissions(ImmutableSet.of(1, 2))
                .setPubliclyVisibleTargetPackage(new PackageIdentifier("pkgFoo", new byte[32]))
                .build();
        InternalVisibilityConfig config = new InternalVisibilityConfig.Builder("namespace")
                .setNotDisplayedBySystem(false)
                .addVisibleToConfig(visibleToConfig)
                .build();

        mAppSearchImpl.setBlobNamespaceVisibility("package", "db1", ImmutableList.of(config),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* callStatsBuilder= */ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
    }

    @Test
    public void testRemoveByQuery_multipleNamespaces_returnsDeletedIds()
            throws Exception {
        List<AppSearchSchema> schemas = Arrays.asList(
                new AppSearchSchema.Builder("Type1")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build(),
                new AppSearchSchema.Builder("Type2")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        GenericDocument doc1 = new GenericDocument.Builder<>("namespace1", "id", "Type1")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package", "database", doc1,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        GenericDocument doc2 = new GenericDocument.Builder<>("namespace2", "id", "Type1")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                doc2,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        GenericDocument doc3 = new GenericDocument.Builder<>("namespace1", "id2", "Type2")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                doc3,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", /* queryExpression= */ "foo",
                new SearchSpec.Builder().addFilterSchemas("Type1").setTermMatch(
                        SearchSpec.TERM_MATCH_PREFIX).build(), deletedIds,
                /* statsBuilder= */ null, /* callStatsBuilder= */null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id");
        assertThat(deletedIds).containsKey("namespace2");
        assertThat(deletedIds.get("namespace2")).containsExactly("id");
    }

    @Test
    public void testRemoveByQuery_multipleTypes_returnsDeletedIds()
            throws Exception {
        List<AppSearchSchema> schemas = Arrays.asList(
                new AppSearchSchema.Builder("Type1")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build(),
                new AppSearchSchema.Builder("Type2")
                        .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                                .setTokenizerType(
                                        AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        GenericDocument doc1 = new GenericDocument.Builder<>("namespace1", "id", "Type1")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package", "database", doc1,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        GenericDocument doc2 = new GenericDocument.Builder<>("namespace2", "id", "Type1")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                doc2,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);
        GenericDocument doc3 = new GenericDocument.Builder<>("namespace1", "id2", "Type2")
                .setPropertyString("body", "foo bar baz")
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                doc3,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        Map<String, Set<String>> deletedIds = new ArrayMap<>();
        mAppSearchImpl.removeByQuery("package", "database", /* queryExpression= */ "foo",
                new SearchSpec.Builder().addFilterNamespaces("namespace1").setTermMatch(
                        SearchSpec.TERM_MATCH_PREFIX).build(), deletedIds,
                /* statsBuilder= */ null, /* callStatsBuilder= */null);
        assertThat(deletedIds).containsKey("namespace1");
        assertThat(deletedIds.get("namespace1")).containsExactly("id", "id2");
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DELETE_PROPAGATION_RW)
    public void testHandleExpiredDocuments() throws AppSearchException, InterruptedException {
        AppSearchConfig customConfig =
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()) {
                    @Override
                    public boolean enableIcingBackgroundTaskScheduler() {
                        // Disable Icing background task scheduler, so handle expired documents
                        // won't be triggered there, and it can be tested here.
                        return false;
                    }

                    @Override
                    public long getExpiredDocumentPurgingThresholdMillis() {
                        return 0;
                    }
                };
        mAppSearchImpl.close();
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        customConfig,
                        new AppSearchUserPlugins.Builder().build(),
                        ALWAYS_OPTIMIZE);

        AppSearchSchema personSchema = new AppSearchSchema.Builder("Person").build();
        AppSearchSchema emailSchema =
                new AppSearchSchema.Builder("Email")
                        .addProperty(
                                new AppSearchSchema.StringPropertyConfig.Builder("sender")
                                        .setJoinableValueType(
                                                AppSearchSchema.StringPropertyConfig
                                                        .JOINABLE_VALUE_TYPE_QUALIFIED_ID)
                                        .setDeletePropagationType(
                                                AppSearchSchema.StringPropertyConfig
                                                        .DELETE_PROPAGATION_TYPE_PROPAGATE_FROM)
                                        .build())
                        .build();
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(personSchema, emailSchema),
                        /* visibilityConfigs= */ Collections.emptyList(),
                        /* accountPropertyPaths= */ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert documents.
        long docCreationTimeMillis = System.currentTimeMillis();
        GenericDocument person1 =
                new GenericDocument.Builder<>("namespace", "Alice", "Person")
                        .setCreationTimestampMillis(docCreationTimeMillis)
                        .setTtlMillis(10000_000) // Expires in 10000 seconds.
                        .build();
        GenericDocument person2 =
                new GenericDocument.Builder<>("namespace", "Bob", "Person")
                        .setCreationTimestampMillis(docCreationTimeMillis)
                        .setTtlMillis(20) // Expires in 20 ms.
                        .build();
        GenericDocument person3 =
                new GenericDocument.Builder<>("namespace", "Eve", "Person")
                        .setCreationTimestampMillis(docCreationTimeMillis)
                        .setTtlMillis(20000_000) // Expires in 20000 seconds.
                        .build();
        GenericDocument email1 =
                new GenericDocument.Builder<>("namespace", "email1", "Email") // Never expires.
                        .setPropertyString("sender", "package$database/namespace#Eve")
                        .build();
        GenericDocument email2 =
                new GenericDocument.Builder<>("namespace", "email2", "Email") // Never expires.
                        .setPropertyString("sender", "package$database/namespace#Alice")
                        .build();
        GenericDocument email3 =
                new GenericDocument.Builder<>("namespace", "email3", "Email") // Never expires.
                        .setPropertyString("sender", "package$database/namespace#Bob")
                        .build();

        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> batchResultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package",
                "database",
                ImmutableList.of(person1, person2, person3, email1, email2, email3),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                batchResultBuilder,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                PersistType.Code.UNKNOWN,
                /* callStatsBuilder= */ null);
        AppSearchBatchResult<String, InternalPutDocumentResponse> batchResult =
                batchResultBuilder.build();
        assertThat(batchResult.getSuccesses().keySet())
                .containsExactly("Alice", "Bob", "Eve", "email1", "email2", "email3");

        // Document "Bob" expires at t = docCreationTimeMillis + 20. We chose 20ms as the TTL
        // because:
        // - In the unit test, the waiting time (via sleep) should be as short as possible.
        // - However, put API rejects an already expired document, so the TTL should also consider
        //   the delay before the batch put request is sent to Icing and proceeded.
        // - Therefore, pick 20ms as the TTL.
        //
        // Sleep until document "Bob" expires and call handleExpiredDocuments to purge it and
        // propagate deletion to its child document "email3".
        SystemClock.sleep(Long.max(docCreationTimeMillis + 20 - System.currentTimeMillis(), 0));
        HandleExpiredDocumentsResultProto resultProto =
                mAppSearchImpl.handleExpiredDocuments(/* callStatsBuilder= */ null);

        // Both "Bob" and "email3" should be purged. Although email3 was not expired, the parent
        // document "Bob" was expired, so delete propagation should be applied to email3.
        assertThat(resultProto.getNumExpiredDocuments()).isEqualTo(1);
        assertThat(resultProto.getNumPropagatedDeletedDocuments()).isEqualTo(1);
        assertThat(resultProto.getNextExpirationTimestampMs())
                .isEqualTo(docCreationTimeMillis + 10000_000);
        String prefix = PrefixUtil.createPrefix("package", "database");
        assertThat(resultProto.getDeletedDocumentGroupInfo().getGroupsCount()).isEqualTo(2);

        DocumentGroupInfoProto.GroupEntryProto personGroupEntry =
                getDocumentGroupEntry(
                        resultProto.getDeletedDocumentGroupInfo(),
                        prefix + "Person",
                        prefix + "namespace");
        assertThat(personGroupEntry).isNotNull();
        assertThat(personGroupEntry.getSchema()).isEqualTo(prefix + "Person");
        assertThat(personGroupEntry.getNameSpace()).isEqualTo(prefix + "namespace");
        assertThat(personGroupEntry.getUrisList()).containsExactly("Bob");

        DocumentGroupInfoProto.GroupEntryProto emailGroupEntry =
                getDocumentGroupEntry(
                        resultProto.getDeletedDocumentGroupInfo(),
                        prefix + "Email",
                        prefix + "namespace");
        assertThat(emailGroupEntry).isNotNull();
        assertThat(emailGroupEntry.getSchema()).isEqualTo(prefix + "Email");
        assertThat(emailGroupEntry.getNameSpace()).isEqualTo(prefix + "namespace");
        assertThat(emailGroupEntry.getUrisList()).containsExactly("email3");

        // Verify email3 document is not retrievable.
        AppSearchException e =
                assertThrows(
                        AppSearchException.class,
                        () ->
                                mAppSearchImpl.getDocument(
                                        "package",
                                        "database",
                                        "namespace",
                                        "email3",
                                        /* typePropertyPaths= */ Collections.emptyMap(),
                                        /* callStatsBuilder= */ null));
        assertThat(e.getMessage()).endsWith("not found.");

        // Sanity check that email1 and email2 still exist.
        GenericDocument email1Fetched =
                mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "email1",
                        /* typePropertyPaths= */ Collections.emptyMap(),
                        /* callStatsBuilder= */ null);
        assertThat(email1Fetched).isEqualTo(email1);

        GenericDocument email2Fetched =
                mAppSearchImpl.getDocument(
                        "package",
                        "database",
                        "namespace",
                        "email2",
                        /* typePropertyPaths= */ Collections.emptyMap(),
                        /* callStatsBuilder= */ null);
        assertThat(email2Fetched).isEqualTo(email2);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_DELETE_PROPAGATION_RW)
    public void testHandleExpiredDocuments_shouldSetNeedsPersistTypeCorrectly()
            throws AppSearchException, InterruptedException {
        AppSearchConfig customConfig =
                new AppSearchConfigImpl(
                        new UnlimitedLimitConfig(), new LocalStorageIcingOptionsConfig()) {
                    @Override
                    public boolean enableIcingBackgroundTaskScheduler() {
                        // Disable Icing background task scheduler, so handle expired documents
                        // won't be triggered there, and it can be tested here.
                        return false;
                    }

                    @Override
                    public long getExpiredDocumentPurgingThresholdMillis() {
                        return 0;
                    }
                };
        mAppSearchImpl.close();
        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        customConfig,
                        new AppSearchUserPlugins.Builder().build(),
                        ALWAYS_OPTIMIZE);

        AppSearchSchema personSchema = new AppSearchSchema.Builder("Person").build();
        InternalSetSchemaResponse internalSetSchemaResponse =
                mAppSearchImpl.setSchema(
                        "package",
                        "database",
                        ImmutableList.of(personSchema),
                        /* visibilityConfigs= */ Collections.emptyList(),
                        /* accountPropertyPaths= */ ImmutableMap.of(),
                        /* forceOverride= */ false,
                        /* version= */ 0,
                        /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                        /* setSchemaStatsBuilder= */ null,
                        /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // Insert document.
        long docCreationTimeMillis = System.currentTimeMillis();
        GenericDocument person =
                new GenericDocument.Builder<>("namespace", "Bob", "Person")
                        .setCreationTimestampMillis(docCreationTimeMillis)
                        .setTtlMillis(100) // Expires in 100 ms.
                        .build();
        AppSearchBatchResult.Builder<String, InternalPutDocumentResponse> batchResultBuilder =
                new AppSearchBatchResult.Builder<>();
        mAppSearchImpl.batchPutDocuments(
                "package",
                "database",
                ImmutableList.of(person),
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                batchResultBuilder,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                PersistType.Code.UNKNOWN,
                /* callStatsBuilder= */ null);
        AppSearchBatchResult<String, InternalPutDocumentResponse> batchResult =
                batchResultBuilder.build();
        assertThat(batchResult.getSuccesses().keySet()).containsExactly("Bob");
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);

        // Call handleExpiredDocuments immediately. Nothing was purged.
        HandleExpiredDocumentsResultProto resultProto1 =
                mAppSearchImpl.handleExpiredDocuments(/* callStatsBuilder= */ null);
        assertThat(resultProto1.getNumExpiredDocuments()).isEqualTo(0);
        assertThat(resultProto1.getNumPropagatedDeletedDocuments()).isEqualTo(0);
        assertThat(resultProto1.getNextExpirationTimestampMs())
                .isEqualTo(docCreationTimeMillis + 100);
        // NeedsPersistType should be UNKNOWN.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);

        // Document expires at t = docCreationTimeMillis + 100. We chose 100ms as the TTL because:
        // - In the unit test, the waiting time (via sleep) should be as short as possible.
        // - However, put API rejects an already expired document, so the TTL should also consider
        //   the delay before the batch put request is sent to Icing and proceeded.
        // - Also in this test, the 1st call of handleExpiredDocuments (see above) must be done
        //   earlier than the document expiration time, in order to simulate the scenario "no
        //   expired document was purged". So the TTL should cover the entire delay between document
        //   creation time and the 1st call of handleExpiredDocuments. This includes the end-to-end
        //   latency of batchPutDocuments which is usually up to several ten milliseconds.
        // - Therefore, pick 100ms as the TTL.
        //
        // Sleep until the document expires and call handleExpiredDocuments for the 2nd time to
        // purge it.
        SystemClock.sleep(docCreationTimeMillis + 100 - System.currentTimeMillis());
        HandleExpiredDocumentsResultProto resultProto2 =
                mAppSearchImpl.handleExpiredDocuments(/* callStatsBuilder= */ null);

        // One document was expired and purged. NeedsPersistToDisk should be set to true.
        assertThat(resultProto2.getNumExpiredDocuments()).isEqualTo(1);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(AppSearchImpl.DEFAULT_PERSIST_TYPE);
    }

    @Test
    public void testMaintainAnnIndex() throws Exception {
        // Reset the type just in case a previous test left the value.
        mAppSearchImpl.getAndResetNeedsPersistType();

        // Call maintainAnnIndex with default options.
        MaintainAnnIndexOptions options = MaintainAnnIndexOptions.getDefaultInstance();
        MaintainAnnIndexResultProto resultProto =
                mAppSearchImpl.maintainAnnIndex(options, /* callStatsBuilder= */ null);

        // Verify that it completes successfully.
        assertThat(resultProto.getStatus().getCode()).isEqualTo(StatusProto.Code.OK);

        // Since we didn't add any embeddings, actual_iterations should be 0.
        assertThat(resultProto.getActualIterations()).isEqualTo(0);

        // NeedsPersistToDisk should be false because actual_iterations is 0.
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testAnnEmbeddingSearch() throws Exception {
        // 1. Set schema with ANN embedding property
        List<AppSearchSchema> schemas = Collections.singletonList(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.EmbeddingPropertyConfig.Builder(
                                "annEmbedding")
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setIndexingType(
                                        AppSearchSchema.EmbeddingPropertyConfig
                                                .INDEXING_TYPE_APPROXIMATE_NEAREST_NEIGHBOR)
                                .build())
                        .build());
        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /* forceOverride= */ false,
                /* version= */ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /* setSchemaStatsBuilder= */ null,
                /* callStatsBuilder= */ null);
        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();

        // 2. Put documents with embeddings
        EmbeddingVector embedding1 =
                new EmbeddingVector(
                        new float[]{1.0f, 2.0f, 3.0f}, "model_v1");
        GenericDocument document1 = new GenericDocument.Builder<>("namespace", "id1", "Type")
                .setPropertyEmbedding("annEmbedding", embedding1)
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document1,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        EmbeddingVector embedding2 =
                new EmbeddingVector(
                        new float[]{-1.0f, -2.0f, -3.0f}, "model_v1");
        GenericDocument document2 = new GenericDocument.Builder<>("namespace", "id2", "Type")
                .setPropertyEmbedding("annEmbedding", embedding2)
                .build();
        mAppSearchImpl.putDocument(
                "package",
                "database",
                document2,
                /* sendChangeNotifications= */ false,
                /* logger= */ null,
                /* callStatsBuilder= */ null);

        // 3. Query before maintainAnnIndex
        SearchSpec searchSpec = new SearchSpec.Builder()
                .setDefaultEmbeddingSearchMetricType(
                        SearchSpec.EMBEDDING_SEARCH_METRIC_TYPE_DOT_PRODUCT)
                .addEmbeddingParameters(embedding1)
                .setListFilterQueryLanguageEnabled(true)
                .build();

        SearchResultPage searchResultPage = mAppSearchImpl.query(
                "package",
                "database",
                "semanticSearch(getEmbeddingParameter(0))",
                searchSpec,
                /*callerAccess=*/ null,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument().getId()).isEqualTo(
                "id2");
        assertThat(searchResultPage.getResults().get(1).getGenericDocument().getId()).isEqualTo(
                "id1");

        // 4. Call maintainAnnIndex
        MaintainAnnIndexOptions options = MaintainAnnIndexOptions.newBuilder()
                .setMinSizeForIvf(1)
                .build();
        MaintainAnnIndexResultProto resultProto =
                mAppSearchImpl.maintainAnnIndex(options, /* callStatsBuilder= */ null);
        assertThat(resultProto.getStatus().getCode()).isEqualTo(StatusProto.Code.OK);
        assertThat(resultProto.getActualIterations()).isGreaterThan(0);

        // 5. Query after maintainAnnIndex
        searchResultPage = mAppSearchImpl.query(
                "package",
                "database",
                "semanticSearch(getEmbeddingParameter(0))",
                searchSpec,
                /*callerAccess=*/ null,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);

        assertThat(searchResultPage.getResults()).hasSize(2);
        assertThat(searchResultPage.getResults().get(0).getGenericDocument().getId()).isEqualTo(
                "id2");
        assertThat(searchResultPage.getResults().get(1).getGenericDocument().getId()).isEqualTo(
                "id1");
    }

    private SchemaProto getSchemaProtoWithDatabase(SchemaProto schema) throws AppSearchException {
        SchemaProto.Builder schemaBuilder = SchemaProto.newBuilder();
        for (int i = 0; i < schema.getTypesList().size(); i++) {
            SchemaTypeConfigProto type = schema.getTypes(i);
            SchemaTypeConfigProto.Builder typeBuilder = SchemaTypeConfigProto.newBuilder(type)
                    .setDatabase(getPrefix(type.getSchemaType()));
            schemaBuilder.addTypes(typeBuilder);
        }
        return schemaBuilder.build();
    }

    // Mocks all methods that are called during AppSearchImpl#create to return successful statuses.
    private void setUpSuccessfulMocksForCreation() {
        // Setup Icing mock to fail the first init call, but then succeed
        InitializeResultProto okInit =
                InitializeResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.initialize()).thenReturn(okInit);

        GetSchemaResultProto successGetSchema =
                GetSchemaResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getSchema()).thenReturn(successGetSchema);
        when(mMockIcingSearchEngine.getSchemaForDatabase(any())).thenReturn(successGetSchema);

        StorageInfoResultProto successGetStorageInfo =
                StorageInfoResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.getStorageInfo()).thenReturn(successGetStorageInfo);

        ResetResultProto successReset =
                ResetResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.reset()).thenReturn(successReset);

        SetSchemaResultProto successSetSchema =
                SetSchemaResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.setSchemaWithRequestProto(any())).thenReturn(successSetSchema);

        PersistToDiskResultProto successPersist =
                PersistToDiskResultProto.newBuilder().setStatus(OK).build();
        when(mMockIcingSearchEngine.persistToDisk(any())).thenReturn(successPersist);
    }

    private static DocumentGroupInfoProto.GroupEntryProto getDocumentGroupEntry(
            DocumentGroupInfoProto documentGroupInfo, String schema, String namespace) {
        for (DocumentGroupInfoProto.GroupEntryProto documentGroupEntry :
                documentGroupInfo.getGroupsList()) {
            if (documentGroupEntry.getSchema().equals(schema)
                    && documentGroupEntry.getNameSpace().equals(namespace)) {
                return documentGroupEntry;
            }
        }
        return null;
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_ACCOUNT_PROPERTY_INCOMPATIBILITY_CHECK)
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS)
    public void testSetSchema_promoteToAccountProperty_compatible() throws Exception {
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                                AppSearchAccount.SCHEMA_TYPE)
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setShouldIndexNestedProperties(true)
                                .build())
                        .build(),
                AppSearchAccount.SCHEMA);

        mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*callStatsBuilder=*/ null);

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of("Type", Collections.singleton("account")),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*callStatsBuilder=*/ null);

        assertThat(internalSetSchemaResponse.isSuccess()).isTrue();
        assertThat(internalSetSchemaResponse.getSetSchemaResponse().getIncompatibleTypes())
                .isEmpty();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_ACCOUNT_PROPERTY_INCOMPATIBILITY_CHECK)
    public void testSetSchema_promoteToAccountProperty_incompatible() throws Exception {
        List<AppSearchSchema> schemas = ImmutableList.of(
                new AppSearchSchema.Builder("Type")
                        .addProperty(new AppSearchSchema.DocumentPropertyConfig.Builder("account",
                                AppSearchAccount.SCHEMA_TYPE)
                                .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                                .setShouldIndexNestedProperties(true)
                                .build())
                        .build(),
                AppSearchAccount.SCHEMA);

        mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*callStatsBuilder=*/ null);

        InternalSetSchemaResponse internalSetSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database1",
                schemas,
                /*visibilityConfigs=*/ Collections.emptyList(),
                /*accountPropertyPaths=*/ ImmutableMap.of("Type", Collections.singleton("account")),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*callStatsBuilder=*/ null);

        assertThat(internalSetSchemaResponse.isSuccess()).isFalse();
        assertThat(internalSetSchemaResponse.getSetSchemaResponse().getIncompatibleTypes())
                .containsExactly("Type");
    }

    @Test
    public void testRetrieveFileDescriptor_pathTraversalBlocked()
        throws Exception {
        // This test only applies if managing blob files is enabled.
        org.junit.Assume.assumeTrue(Flags.enableAppSearchManageBlobFiles());

        setUpSuccessfulMocksForCreation();

        // Mock openWriteBlob to return a BlobProto with a path traversal
        // file name
        BlobProto pathTraversalBlob = BlobProto.newBuilder()
                .setStatus(StatusProto.newBuilder()
                               .setCode(StatusProto.Code.OK).build())
                .setFileName("../../../etc/passwd")
                .build();
        when(mMockIcingSearchEngine.openWriteBlob(any()))
            .thenReturn(pathTraversalBlob);

        mAppSearchImpl =
                AppSearchImpl.create(
                        mAppSearchDir,
                        new AppSearchConfigImpl(
                                new UnlimitedLimitConfig(),
                            new LocalStorageIcingOptionsConfig()),
                        new AppSearchUserPlugins.Builder()
                                .setIcingSearchEngine(mMockIcingSearchEngine)
                                .setRevocableFileDescriptorStore(
                                        new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                                .build(),
                        ALWAYS_OPTIMIZE);

        AppSearchBlobHandle handle = AppSearchBlobHandle.createWithSha256(
                new byte[32], "package", "db1", "ns");

        AppSearchException exception = assertThrows(AppSearchException.class,
            () ->
                mAppSearchImpl.openWriteBlob("package", "db1",
                    handle,
                    /* callingUid= */ InternalVisibilityConfig.INVALID_UID,
                    /* callStatsBuilder= */ null)
        );
        assertThat(exception.getResultCode())
            .isEqualTo(AppSearchResult.RESULT_SECURITY_ERROR);
        assertThat(exception.getMessage()).contains("Path traversal detected");
    }

    @Test
    public void testUpdateNeedsPersistType() throws Exception {
        mAppSearchImpl.getAndResetNeedsPersistType();

        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.LITE);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType()).isEqualTo(PersistType.Code.LITE);

        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.RECOVERY_PROOF);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);

        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.FULL);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType()).isEqualTo(PersistType.Code.FULL);

        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.SHUTDOWN);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.SHUTDOWN);

        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.DESTRUCTOR);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.DESTRUCTOR);
    }

    @Test
    public void testUpdateNeedsPersistType_shouldOverwriteTypeWithStrongerLevel() throws Exception {
        mAppSearchImpl.getAndResetNeedsPersistType();

        // Write LITE and RECOVERY_PROOF. The final value should be RECOVERY_PROOF.
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.LITE);
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.RECOVERY_PROOF);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);

        // Write LITE and FULL. The final value should be FULL.
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.LITE);
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.FULL);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType()).isEqualTo(PersistType.Code.FULL);

        // Write RECOVERY_PROOF and FULL. The final value should be FULL.
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.RECOVERY_PROOF);
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.FULL);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType()).isEqualTo(PersistType.Code.FULL);
    }

    @Test
    public void testUpdateNeedsPersistType_shouldNotOverwriteTypeWithWeakerLevel()
            throws Exception {
        mAppSearchImpl.getAndResetNeedsPersistType();

        // Write RECOVERY_PROOF and LITE. The final value should be RECOVERY_PROOF.
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.RECOVERY_PROOF);
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.LITE);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.RECOVERY_PROOF);

        // Write FULL and LITE. The final value should be FULL.
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.FULL);
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.LITE);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType()).isEqualTo(PersistType.Code.FULL);

        // Write FULL and RECOVERY_PROOF. The final value should be FULL.
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.FULL);
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.RECOVERY_PROOF);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType()).isEqualTo(PersistType.Code.FULL);
    }

    @Test
    public void testPersistToDisk_shouldResetNeedsPersistTypeWithStrongerLevelCall()
            throws Exception {
        // Call persistToDisk with a stronger persistType. Should reset to UNKNOWN.
        mAppSearchImpl.getAndResetNeedsPersistType();
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.LITE);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_SET_SCHEMA,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testPersistToDisk_shouldResetNeedsPersistTypeWithEquivalentLevelCall()
            throws Exception {
        // Call persistToDisk with the same persistType. Should reset to UNKNOWN.
        mAppSearchImpl.getAndResetNeedsPersistType();
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.RECOVERY_PROOF);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_SET_SCHEMA,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.UNKNOWN);
    }

    @Test
    public void testPersistToDisk_shouldNotResetNeedsPersistTypeWithWeakerLevelCall()
            throws Exception {
        // Call persistToDisk with a weaker persistType. Should not reset.
        mAppSearchImpl.getAndResetNeedsPersistType();
        mAppSearchImpl.updateNeedsPersistType(PersistType.Code.FULL);
        mAppSearchImpl.persistToDisk("package", BaseStats.CALL_TYPE_SET_SCHEMA,
                PersistType.Code.RECOVERY_PROOF, /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(mAppSearchImpl.getAndResetNeedsPersistType())
                .isEqualTo(PersistType.Code.FULL);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS)
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void testSamePackageTagRestriction_localReadsDelegateToVisibilityChecker()
            throws Exception {
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        VisibilityChecker tagDenyingChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(
                    @NonNull CallerAccess callerAccess,
                    @NonNull String packageName,
                    @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                return !VisibilityUtil.hasTagRestrictionForPackage(
                        visibilityStore.getVisibility(prefixedSchema), packageName);
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                mUnlimitedConfig,
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(tagDenyingChecker)
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                        .build(),
                ALWAYS_OPTIMIZE);

        AppSearchSchema restrictedSchema = new AppSearchSchema.Builder("RestrictedType")
                .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setTokenizerType(
                                AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                        .setIndexingType(
                                AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                        .build())
                .build();
        AppSearchSchema unrestrictedSchema = new AppSearchSchema.Builder("UnrestrictedType")
                .addProperty(new AppSearchSchema.StringPropertyConfig.Builder("body")
                        .setCardinality(AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                        .setTokenizerType(
                                AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                        .setIndexingType(
                                AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                        .build())
                .build();

        SchemaVisibilityConfig ownPackageTagConfig = new SchemaVisibilityConfig.Builder()
                .setAllowedPackageWithTags(
                        new PackageIdentifier("package", new byte[32]),
                        ImmutableSet.of("tagA"))
                .build();
        InternalSetSchemaResponse setSchemaResponse = mAppSearchImpl.setSchema(
                "package",
                "database",
                ImmutableList.of(restrictedSchema, unrestrictedSchema),
                ImmutableList.of(
                        new InternalVisibilityConfig.Builder("RestrictedType")
                                .setNotDisplayedBySystem(true)
                                .addVisibleToConfig(ownPackageTagConfig)
                                .build()),
                /*accountPropertyPaths=*/ Collections.emptyMap(),
                /*forceOverride=*/ false,
                /*version=*/ 0,
                /*callingUid=*/ InternalVisibilityConfig.INVALID_UID,
                /*setSchemaStatsBuilder=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(setSchemaResponse.isSuccess()).isTrue();

        GenericDocument restrictedDoc = new GenericDocument.Builder<>("ns", "id1", "RestrictedType")
                .setPropertyString("body", "secretword")
                .build();
        GenericDocument unrestrictedDoc =
                new GenericDocument.Builder<>("ns", "id2", "UnrestrictedType")
                        .setPropertyString("body", "publicword")
                        .build();
        mAppSearchImpl.putDocument("package", "database", restrictedDoc,
                /*sendChangeNotifications=*/ false, /*logger=*/ null, /*callStatsBuilder=*/ null);
        mAppSearchImpl.putDocument("package", "database", unrestrictedDoc,
                /*sendChangeNotifications=*/ false, /*logger=*/ null, /*callStatsBuilder=*/ null);

        CallerAccess selfAccess = new CallerAccess("package");

        GetSchemaResponse schemaResponse = mAppSearchImpl.getSchema(
                "package", "database", selfAccess, /*callStatsBuilder=*/ null);
        assertThat(schemaResponse.getSchemas()).containsExactly(unrestrictedSchema);

        AppSearchBatchResult<String, GenericDocument> batchResult =
                mAppSearchImpl.batchGetDocuments(
                        "package",
                        "database",
                        new GetByDocumentIdRequest.Builder("ns").addIds("id1", "id2").build(),
                        selfAccess,
                        /*callStatsBuilder=*/ null);
        assertThat(batchResult.getSuccesses()).containsExactly("id2", unrestrictedDoc);
        assertThat(batchResult.getFailures().get("id1").getResultCode())
                .isEqualTo(AppSearchResult.RESULT_NOT_FOUND);

        SearchResultPage page = mAppSearchImpl.query(
                "package",
                "database",
                /*queryExpression=*/ "",
                new SearchSpec.Builder().build(),
                selfAccess,
                /*logger=*/ null,
                /*callStatsBuilder=*/ null);
        assertThat(page.getResults()).hasSize(1);
        assertThat(page.getResults().get(0).getGenericDocument()).isEqualTo(unrestrictedDoc);

        List<SearchSuggestionResult> suggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/ "s",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/ 10).build(),
                selfAccess,
                /*callStatsBuilder=*/ null);
        assertThat(suggestions).isEmpty();

        List<SearchSuggestionResult> publicSuggestions = mAppSearchImpl.searchSuggestion(
                "package",
                "database",
                /*suggestionQueryExpression=*/ "p",
                new SearchSuggestionSpec.Builder(/*totalResultCount=*/ 10).build(),
                selfAccess,
                /*callStatsBuilder=*/ null);
        assertThat(publicSuggestions).hasSize(1);
        assertThat(publicSuggestions.get(0).getSuggestedResult()).isEqualTo("publicword");

        // Blob openReadBlob also delegates to VisibilityChecker for own-package tag restrictions.
        byte[] data = generateRandomBytes(1024);
        byte[] digest = calculateDigest(data);
        AppSearchBlobHandle restrictedHandle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "database", "restrictedNs");
        AppSearchBlobHandle unrestrictedHandle =
                AppSearchBlobHandle.createWithSha256(
                        digest, "package", "database", "unrestrictedNs");
        for (AppSearchBlobHandle handle : ImmutableList.of(restrictedHandle, unrestrictedHandle)) {
            try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob(
                    "package",
                    "database",
                    handle,
                    /*callingUid=*/ InternalVisibilityConfig.INVALID_UID,
                    /*callStatsBuilder=*/ null);
                    OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
                out.write(data);
            }
            mAppSearchImpl.commitBlob(
                    "package",
                    "database",
                    handle,
                    /*symmetricKey=*/ null,
                    /*aeadParams=*/ null,
                    /*ownerTag=*/ null,
                    /*callStatsBuilder=*/ null);
        }
        mAppSearchImpl.setBlobNamespaceVisibility(
                "package",
                "database",
                ImmutableList.of(
                        new InternalVisibilityConfig.Builder("restrictedNs")
                                .setNotDisplayedBySystem(true)
                                .addVisibleToConfig(ownPackageTagConfig)
                                .build()),
                /*callingUid=*/ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/ null);
        AppSearchException exception = assertThrows(
                AppSearchException.class,
                () -> mAppSearchImpl.openReadBlob(
                        "package",
                        "database",
                        restrictedHandle,
                        selfAccess,
                        /*callStatsBuilder=*/ null));
        assertThat(exception.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);

        byte[] readBytes = new byte[data.length];
        try (ParcelFileDescriptor readPfd = mAppSearchImpl.openReadBlob(
                "package",
                "database",
                unrestrictedHandle,
                selfAccess,
                /*callStatsBuilder=*/ null);
                InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(readPfd)) {
            assertThat(in.read(readBytes)).isEqualTo(data.length);
        }
        assertThat(readBytes).isEqualTo(data);
    }

    @Test
    @RequiresFlagsEnabled({
        Flags.FLAG_ENABLE_SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS,
        Flags.FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB
    })
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    public void testSamePackageTagRestriction_rewrapBlobKeyDelegatesToVisibilityChecker()
            throws Exception {
        mAppSearchImpl.close();
        File tempFolder = mTemporaryFolder.newFolder();
        LaunchVmFeatures launchVmFeatures = new LaunchVmFeatures();
        launchVmFeatures.setVmEnabled(true);
        VisibilityChecker tagDenyingChecker = new VisibilityChecker() {
            @Override
            public boolean isSchemaSearchableByCaller(
                    @NonNull CallerAccess callerAccess,
                    @NonNull String packageName,
                    @NonNull String prefixedSchema,
                    @NonNull VisibilityStore visibilityStore) {
                return !VisibilityUtil.hasTagRestrictionForPackage(
                        visibilityStore.getVisibility(prefixedSchema), packageName);
            }

            @Override
            public boolean doesCallerHaveSystemAccess(
                    @NonNull String callerPackageName, int callerUid) {
                return false;
            }

            @Override
            public boolean isPrivateComputeCoreUid(int uid) {
                return false;
            }
        };
        mAppSearchImpl = AppSearchImpl.create(
                tempFolder,
                mUnlimitedConfig,
                new AppSearchUserPlugins.Builder()
                        .setVisibilityChecker(tagDenyingChecker)
                        .setRevocableFileDescriptorStore(
                                new JetpackRevocableFileDescriptorStore(mUnlimitedConfig))
                        .setIcingSearchEngine(
                                new FakeVmIcingSearchEngine(
                                        mUnlimitedConfig.toIcingSearchEngineOptions(
                                                tempFolder.getAbsolutePath(),
                                                /*isVmEnabled=*/ true),
                                        IcingSearchEngineInterface.Environment
                                                .ISOLATED_WITH_PER_USER_STORAGE))
                        .setLaunchVmFeatures(launchVmFeatures)
                        .build(),
                ALWAYS_OPTIMIZE);

        SchemaVisibilityConfig ownPackageTagConfig = new SchemaVisibilityConfig.Builder()
                .setAllowedPackageWithTags(
                        new PackageIdentifier("package", new byte[] {1}),
                        ImmutableSet.of("tagA"))
                .build();
        byte[] data = generateRandomBytes(1024);
        byte[] digest = calculateDigest(data);
        byte[] symmetricKey = generateRandomBytes(32);
        byte[] aeadParams = new byte[] {5, 6, 7, 8};
        byte[] ownerTag = new byte[] {9, 10};
        AppSearchBlobHandle restrictedHandle =
                AppSearchBlobHandle.createWithSha256(digest, "package", "database", "restrictedNs");
        AppSearchBlobHandle unrestrictedHandle =
                AppSearchBlobHandle.createWithSha256(
                        digest, "package", "database", "unrestrictedNs");
        for (AppSearchBlobHandle handle : ImmutableList.of(restrictedHandle, unrestrictedHandle)) {
            try (ParcelFileDescriptor writePfd = mAppSearchImpl.openWriteBlob(
                    "package",
                    "database",
                    handle,
                    /*callingUid=*/ InternalVisibilityConfig.INVALID_UID,
                    /*callStatsBuilder=*/ null);
                    OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(writePfd)) {
                out.write(data);
            }
            mAppSearchImpl.commitBlob(
                    "package",
                    "database",
                    handle,
                    symmetricKey,
                    aeadParams,
                    ownerTag,
                    /*callStatsBuilder=*/ null);
        }
        mAppSearchImpl.setBlobNamespaceVisibility(
                "package",
                "database",
                ImmutableList.of(
                        new InternalVisibilityConfig.Builder("restrictedNs")
                                .setNotDisplayedBySystem(true)
                                .addVisibleToConfig(ownPackageTagConfig)
                                .build()),
                /*callingUid=*/ InternalVisibilityConfig.INVALID_UID,
                /*callStatsBuilder=*/ null);

        CallerAccess selfAccess = new CallerAccess("package");
        byte[] serverPublicKey = generateRandomBytes(32);
        byte[] serverAttestation = generateRandomBytes(16);

        AppSearchException exception = assertThrows(
                AppSearchException.class,
                () -> mAppSearchImpl.getWrappedBlobEncryptionKey(
                        "package",
                        "database",
                        restrictedHandle,
                        selfAccess,
                        serverPublicKey,
                        serverAttestation,
                        /*callStatsBuilder=*/ null));
        assertThat(exception.getResultCode()).isEqualTo(AppSearchResult.RESULT_NOT_FOUND);

        WrappedBlobEncryptionKey key = mAppSearchImpl.getWrappedBlobEncryptionKey(
                "package",
                "database",
                unrestrictedHandle,
                selfAccess,
                serverPublicKey,
                serverAttestation,
                /*callStatsBuilder=*/ null);
        assertThat(key.getWrappedDek()).isEqualTo(symmetricKey);
        assertThat(key.getAeadParams()).isEqualTo(aeadParams);
    }

    /**
     * A host {@link IcingSearchEngine} that stands in for an isolated Icing instance in tests.
     *
     * <p>Only an isolated instance can wrap blob keys, so {@link #rewrapBlobKey} returns the stored
     * blob key as is.
     */
    private static final class FakeVmIcingSearchEngine extends IcingSearchEngine {
        private final Environment mEnvironment;

        FakeVmIcingSearchEngine(IcingSearchEngineOptions options, Environment environment) {
            super(options);
            mEnvironment = environment;
        }

        @Override
        public Environment getEnvironment() {
            return mEnvironment;
        }

        @Override
        public BlobProto rewrapBlobKey(
                PropertyProto.BlobHandleProto blobHandle,
                byte[] serverPublicKey,
                byte[] serverAttestation) {
            return getBlobKey(blobHandle);
        }
    }
}
