/*
 * Copyright 2023 The Android Open Source Project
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
package androidx.appsearch.flags;


import androidx.annotation.RestrictTo;
import androidx.appsearch.app.AppSearchSchema;

import java.util.Collection;

/**
 * Flags to control different features.
 *
 * <p>In Jetpack, those values can't be changed during runtime.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class Flags {
    private Flags() {
    }

    // The prefix of all the flags defined for AppSearch. The prefix has
    // "com.android.appsearch.flags", aka the package name for generated AppSearch flag classes in
    // the framework, plus an additional trailing '.'.
    public static final String FLAG_PREFIX = "com.android.appsearch.flags.";

    // The full string values for flags defined in the framework.
    //
    // The values of the static variables are the names of the flag defined in the framework's
    // aconfig files. E.g. "enable_safe_parcelable", with FLAG_PREFIX as the prefix.
    //
    // The name of the each static variable should be "FLAG_" + capitalized value of the flag.

    /** Enable SafeParcelable related features. */
    public static final String FLAG_ENABLE_SAFE_PARCELABLE_2 =
            FLAG_PREFIX + "enable_safe_parcelable_2";

    /** Enable the "hasProperty" function in list filter query expressions. */
    public static final String FLAG_ENABLE_LIST_FILTER_HAS_PROPERTY_FUNCTION =
            FLAG_PREFIX + "enable_list_filter_has_property_function";

    /** Enable Schema Type Grouping related features. */
    public static final String FLAG_ENABLE_GROUPING_TYPE_PER_SCHEMA =
            FLAG_PREFIX + "enable_grouping_type_per_schema";

    /** Enable GenericDocument to take another GenericDocument to copy construct. */
    public static final String FLAG_ENABLE_GENERIC_DOCUMENT_COPY_CONSTRUCTOR =
            FLAG_PREFIX + "enable_generic_document_copy_constructor";

    /**
     * Enable the {@link androidx.appsearch.app.SearchSpec.Builder#addFilterProperties} and
     * {@link androidx.appsearch.app.SearchSuggestionSpec.Builder#addFilterProperties}.
     */
    public static final String FLAG_ENABLE_SEARCH_SPEC_FILTER_PROPERTIES =
            FLAG_PREFIX + "enable_search_spec_filter_properties";
    /**
     * Enable the {@link androidx.appsearch.app.SearchSpec.Builder#setSearchSourceLogTag} method.
     */
    public static final String FLAG_ENABLE_SEARCH_SPEC_SET_SEARCH_SOURCE_LOG_TAG =
            FLAG_PREFIX + "enable_search_spec_set_search_source_log_tag";

    /**
     * Enable {@link androidx.appsearch.app.SearchSpec.Builder#addSearchStringParameters} and
     * {@link androidx.appsearch.app.SearchSuggestionSpec.Builder#addSearchStringParameters}
     * methods.
     */
    public static final String FLAG_ENABLE_SEARCH_SPEC_SEARCH_STRING_PARAMETERS =
            FLAG_PREFIX + "enable_search_spec_search_string_parameters";

    /** Enable addTakenActions API in PutDocumentsRequest. */
    public static final String FLAG_ENABLE_PUT_DOCUMENTS_REQUEST_ADD_TAKEN_ACTIONS =
            FLAG_PREFIX + "enable_put_documents_request_add_taken_actions";

    /** Enable setPubliclyVisibleSchema in SetSchemaRequest. */
    public static final String FLAG_ENABLE_SET_PUBLICLY_VISIBLE_SCHEMA = FLAG_PREFIX
            + "enable_set_publicly_visible_schema";

    /**
     * Enable {@link androidx.appsearch.app.GenericDocument.Builder} to use previously hidden
     * methods.
     */
    public static final String FLAG_ENABLE_GENERIC_DOCUMENT_BUILDER_HIDDEN_METHODS = FLAG_PREFIX
            + "enable_generic_document_builder_hidden_methods";

    public static final String FLAG_ENABLE_SET_SCHEMA_VISIBLE_TO_CONFIGS = FLAG_PREFIX
            + "enable_set_schema_visible_to_configs";

    /** Enable {@link androidx.appsearch.app.EnterpriseGlobalSearchSession}. */
    public static final String FLAG_ENABLE_ENTERPRISE_GLOBAL_SEARCH_SESSION =
            FLAG_PREFIX + "enable_enterprise_global_search_session";

    /**
     * Enable {@link androidx.appsearch.app.AppSearchSchema#getDescription} and
     * {@link androidx.appsearch.app.AppSearchSchema.PropertyConfig#getDescription} and the related
     * builders.
     */
    public static final String FLAG_ENABLE_SCHEMA_DESCRIPTION =
            FLAG_PREFIX + "enable_schema_description";

    /**
     * Enable {@link androidx.appsearch.app.AppSearchResult#RESULT_DENIED} and
     * {@link androidx.appsearch.app.AppSearchResult#RESULT_RATE_LIMITED} which were previously
     * hidden.
     */
    public static final String FLAG_ENABLE_RESULT_DENIED_AND_RESULT_RATE_LIMITED =
            FLAG_PREFIX + "enable_result_denied_and_result_rate_limited";

    /**
     * Enables {@link AppSearchSchema#getParentTypes()},
     * {@link AppSearchSchema.DocumentPropertyConfig#getIndexableNestedProperties()} and variants of
     * {@link AppSearchSchema.DocumentPropertyConfig.Builder#addIndexableNestedProperties(Collection)}}.
     */
    public static final String FLAG_ENABLE_GET_PARENT_TYPES_AND_INDEXABLE_NESTED_PROPERTIES =
            FLAG_PREFIX + "enable_get_parent_types_and_indexable_nested_properties";

    /** Enables informational ranking expressions. */
    public static final String FLAG_ENABLE_INFORMATIONAL_RANKING_EXPRESSIONS =
            FLAG_PREFIX + "enable_informational_ranking_expressions";

    /** Enable empty batch result fix for enterprise GetDocuments. */
    public static final String FLAG_ENABLE_ENTERPRISE_EMPTY_BATCH_RESULT_FIX =
            FLAG_PREFIX + "enable_enterprise_empty_batch_result_fix";

    /** Enables abstract syntax trees to be built and used within AppSearch. */
    public static final String FLAG_ENABLE_ABSTRACT_SYNTAX_TREES =
            FLAG_PREFIX + "enable_abstract_syntax_trees";

    /** Enables the feature of scorable property. */
    public static final String FLAG_ENABLE_SCORABLE_PROPERTY =
            FLAG_PREFIX + "enable_scorable_property";

    /**
     * Enable the {@link androidx.appsearch.app.SearchSpec.Builder#addFilterDocumentIds}.
     */
    public static final String FLAG_ENABLE_SEARCH_SPEC_FILTER_DOCUMENT_IDS =
            FLAG_PREFIX + "enable_search_spec_filter_document_ids";

    /**
     * Enables additional builder copy constructors for
     * {@link androidx.appsearch.app.AppSearchSchema},
     * {@link androidx.appsearch.app.SetSchemaRequest}, {@link androidx.appsearch.app.SearchSpec},
     * {@link androidx.appsearch.app.JoinSpec}, {@link androidx.appsearch.app.AppSearchBatchResult},
     * and {@link androidx.appsearch.app.GetSchemaResponse}.
     */
    public static final String FLAG_ENABLE_ADDITIONAL_BUILDER_COPY_CONSTRUCTORS =
            FLAG_PREFIX + "enable_additional_builder_copy_constructors";

    /**
     * Enables wrapping the parent types of a document in the corresponding
     * {@link androidx.appsearch.app.SearchResult}, instead of in
     * {@link androidx.appsearch.app.GenericDocument}.
     */
    public static final String FLAG_ENABLE_SEARCH_RESULT_PARENT_TYPES =
            FLAG_PREFIX + "enable_search_result_parent_types";

    /** Enable multi-certificate support in PackageIdentifier for PWAs and key rotation. */
    public static final String FLAG_ENABLE_PACKAGE_IDENTIFIER_MULTI_CERT =
            FLAG_PREFIX + "enable_package_identifier_multi_cert";

    /** Enable multi-certificate apps indexing and visibility support for PWAs. */
    public static final String FLAG_ENABLE_APPS_INDEXER_PWA_MULTI_CERT =
            FLAG_PREFIX + "enable_apps_indexer_pwa_multi_cert";

    /** Enables AppSearch to manage blob files. */
    public static final String FLAG_ENABLE_APP_SEARCH_MANAGE_BLOB_FILES =
            FLAG_PREFIX + "enable_app_search_manage_blob_files";

    /** Enables compression threshold. */
    public static final String FLAG_ENABLE_COMPRESSION_THRESHOLD =
            FLAG_PREFIX + "enable_compression_threshold";

    /** Enables {@link androidx.appsearch.app.AppSearchResult#RESULT_ABORTED}. */
    public static final String FLAG_ENABLE_RESULT_ABORTED =
            FLAG_PREFIX + "enable_result_aborted";

    /**
     * Enable retrying the critical section of initialization before resetting as a last resort.
     */
    public static final String FLAG_ENABLE_INITIALIZATION_RETRIES_BEFORE_RESET =
            FLAG_PREFIX + "enable_initialization_retries_before_reset";

    /**
     * Whether to skip interacting with icing if the set schema call is a noop.
     */
    public static final String FLAG_ENABLE_EARLY_SET_SCHEMA_EXIT =
            FLAG_PREFIX + "enable_early_set_schema_exit";

    /**
     * Enables committing encrypted blobs with a DEK that AppSearch stores in the AiSeal pVM.
     */
    public static final String FLAG_ENABLE_COMMIT_ENCRYPTED_BLOB =
            FLAG_PREFIX + "enable_commit_encrypted_blob";

    /**
     * Whether to directly write data to parcel data for remove and commit blob.
     */
    public static final String FLAG_ENABLE_DIRECTLY_WRITE_COMMIT_REMOVE_BLOB_RESPONSE =
            FLAG_PREFIX + "directly_write_commit_remove_blob_response";

    /**
     * Whether to enable deduping schema types' property definitions when storing
     * SchemaTypeConfigs in the schema store.
     */
    public static final String FLAG_ENABLE_SCHEMA_DEFINITION_DEDUPING =
            FLAG_PREFIX + "enable_schema_definition_deduping";

    /**
     * Controls whether a few minor improvements to Optimize and Index Merge are enabled:
     *   * Whether there is an unnecessary PersistToDisk call in Optimize
     *   * Whether there is an unnecessary PersistToDisk call in Index Merge
     *   * Whether DocumentStore Optimize will create unnecessary status messages.
     */
    public static final String FLAG_ENABLE_OPTIMIZE_IMPROVEMENTS =
            FLAG_PREFIX + "enable_optimize_improvements";

    /** Enables delete propagation API. */
    public static final String FLAG_ENABLE_DELETE_PROPAGATION_RW =
            FLAG_PREFIX + "enable_delete_propagation_rw";

    /**
     * Whether to enable wipe out documents under specific property paths when an account is
     * removed.
     */
    public static final String FLAG_ENABLE_SCHEMAS_WIPEOUT_ACCOUNT_PROPERTY_PATHS =
            FLAG_PREFIX + "enable_schemas_wipeout_account_property_paths";

    /**
     * Whether to enable indexing non existent parent qualified id in the join index.
     */
    public static final String FLAG_ENABLE_NON_EXISTENT_QUALIFIED_ID_JOIN =
            FLAG_PREFIX + "enable_non_existent_qualified_id_join";

    /** Enables set SearchFeatures and RankingFeatures APIs. */
    public static final String FLAG_ENABLE_SET_SEARCH_AND_RANKING_FEATURE =
            FLAG_PREFIX + "enable_set_search_and_ranking_feature";

    /**
     * Whether to enable client-side pagination.
     */
    public static final String FLAG_ENABLE_CLIENT_SIDE_PAGINATION =
            FLAG_PREFIX + "enable_client_side_pagination";

    /** Enables embedding approximate nearest neighbor. */
    public static final String FLAG_ENABLE_EMBEDDING_APPROXIMATE_NEAREST_NEIGHBOR =
            FLAG_PREFIX + "enable_embedding_approximate_nearest_neighbor";

    /** Enables embedding pre-quantized data. */
    public static final String FLAG_ENABLE_EMBEDDING_PRE_QUANTIZED_DATA =
            FLAG_PREFIX + "enable_embedding_pre_quantized_data";

    /** Enables database stableness log in Icing. */
    public static final String FLAG_ENABLE_DATABASE_STABLENESS_LOG =
            FLAG_PREFIX + "enable_database_stableness_log";

    /** Enables incompatibility check when promoting a regular property to an account property. */
    public static final String FLAG_ENABLE_ACCOUNT_PROPERTY_INCOMPATIBILITY_CHECK =
            FLAG_PREFIX + "enable_account_property_incompatibility_check";

    /** Controls whether to release schema store cached proto after initialization. */
    public static final String FLAG_RELEASE_SCHEMA_CACHE_AFTER_INITIALIZATION =
            FLAG_PREFIX + "release_schema_cache_after_initialization";

    /**
     * Controls whether to remove schema store move assignment during schema store set schema.
     */
    public static final String FLAG_REMOVE_SCHEMA_STORE_MOVE_ASSIGNMENT =
            FLAG_PREFIX + "remove_schema_store_move_assignment";

    /**
     * Whether to enable fine-grained index rebuilding when schema changes occur.
     */
    public static final String FLAG_ENABLE_FINE_GRAINED_INDEX_REBUILD =
            FLAG_PREFIX + "enable_fine_grained_index_rebuild";

    /**
     * Whether to unblock read requests during ANN index maintenance.
     */
    public static final String FLAG_ENABLE_READ_DURING_ANN_MAINTENANCE =
            FLAG_PREFIX + "enable_read_during_ann_maintenance";

    /** Whether to enable result states optimization. */
    public static final String FLAG_ENABLE_OPTIMIZE_RESULT_STATES =
            FLAG_PREFIX + "enable_optimize_result_states";

    /** Whether to enable the fix for index restoration critical error handling. */
    public static final String FLAG_ENABLE_INDEX_RESTORATION_CRITICAL_ERROR_HANDLING_FIX =
            FLAG_PREFIX + "enable_index_restoration_critical_error_handling_fix";

    /** Whether to enable AppSearch to use needsPersistType decided by Icing. */
    public static final String FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING =
            FLAG_PREFIX + "enable_use_needs_persist_type_from_icing";

    /**
     * Enables encapsulation and isolation for Private Compute Core data in AppSearch.
     */
    public static final String FLAG_ENABLE_PCC_DATA_ENCAPSULATION =
            FLAG_PREFIX + "enable_pcc_data_encapsulation";

    /** Whether to enable optimized scoring of 8-bit quantized embeddings in Icing. */
    public static final String FLAG_ENABLE_QUANTIZATION_SCORING_OPTIMIZATION =
            FLAG_PREFIX + "enable_quantization_scoring_optimization";

    /** Whether to enable the fix for term index flush in Icing. */
    public static final String FLAG_ENABLE_ICING_TERM_INDEX_FLUSH_FIX =
            FLAG_PREFIX + "enable_icing_term_index_flush_fix";

    /**
     * Enables {@link androidx.appsearch.app.SetSchemaRequest#MANAGED_PROFILE_CALENDAR_ACCESS} and
     * {@link androidx.appsearch.app.SetSchemaRequest#MANAGED_PROFILE_SCREENSHOTS_ACCESS} in {@link
     * androidx.appsearch.app.SetSchemaRequest.Builder
     * #addRequiredPermissionsForSchemaTypeVisibility}.
     */
    public static final String FLAG_ENABLE_MANAGED_PROFILE_CALENDAR_SCREENSHOTS =
            FLAG_PREFIX + "enable_managed_profile_calendar_screenshots";

    /**
     * Whether to use the 2-stage Icing optimize (prepare under read lock, then swap under write
     * lock) instead of the single-stage optimize.
     */
    public static final String FLAG_ENABLE_UPGRADABLE_LOCK_AND_TWO_STAGE_OPTIMIZE =
            FLAG_PREFIX + "enable_upgradable_lock_and_two_stage_optimize";

    /**
     * Caches verified PackageIdentifier signing certificates in VisibilityCheckerImpl and SHA-256
     * digests in PackageManagerUtil.
     */
    public static final String FLAG_ENABLE_PACKAGE_SIGNING_CERTIFICATE_CACHE =
            FLAG_PREFIX + "enable_package_signing_certificate_cache";

    /**
     * Enables offline observers, which allow callers to retrieve document changes that happened
     * since a given point in time via
     * {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync}.
     */
    public static final String FLAG_ENABLE_OFFLINE_OBSERVERS =
            FLAG_PREFIX + "enable_offline_observers";

    /**
     * Enables {@link
     * androidx.appsearch.app.SchemaVisibilityConfig.Builder#setAllowedPackageWithTags}, which
     * restricts schema visibility to callers from a package that present specific attribution
     * tags.
     */
    public static final String FLAG_ENABLE_SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS =
            FLAG_PREFIX + "enable_schema_visible_to_package_with_tags";

    /**
     * Whether to truncate the document log and continue with partial data loss when encountering a
     * zero-filled entry during Icing document store recovery.
     */
    public static final String FLAG_ENABLE_HANDLE_ZERO_FILLED_MAGIC_RECOVERY =
            FLAG_PREFIX + "enable_handle_zero_filled_magic_recovery";

    /**
     * Whether to transliterate Hanzi characters to Pinyin during document indexing and
     * snippeting in Icing.
     */
    public static final String FLAG_ENABLE_PINYIN_TRANSLITERATION =
            FLAG_PREFIX + "enable_pinyin_transliteration";

    // Whether the features should be enabled.
    //
    // In Jetpack, those should always return true.

    /** Whether SafeParcelable should be enabled. */
    public static boolean enableSafeParcelable() {
        return true;
    }

    /** Whether the "hasProperty" function in list filter query expressions should be enabled. */
    public static boolean enableListFilterHasPropertyFunction() {
        return true;
    }

    /** Whether Schema Type Grouping should be enabled. */
    public static boolean enableGroupingTypePerSchema() {
        return true;
    }

    /** Whether Generic Document Copy Constructing should be enabled. */
    public static boolean enableGenericDocumentCopyConstructor() {
        return true;
    }

    /**
     * Whether the {@link androidx.appsearch.app.SearchSpec.Builder#addFilterProperties} and
     * {@link androidx.appsearch.app.SearchSuggestionSpec.Builder#addFilterProperties} should be
     * enabled.
     */
    public static boolean enableSearchSpecFilterProperties() {
        return true;
    }

    /**
     * Whether the {@link androidx.appsearch.app.SearchSpec.Builder#setSearchSourceLogTag} should
     * be enabled.
     */
    public static boolean enableSearchSpecSetSearchSourceLogTag() {
        return true;
    }

    /** Whether addTakenActions API in PutDocumentsRequest should be enabled. */
    public static boolean enablePutDocumentsRequestAddTakenActions() {
        return true;
    }

    /** Whether setPubliclyVisibleSchema in SetSchemaRequest.Builder should be enabled. */
    public static boolean enableSetPubliclyVisibleSchema() {
        return true;
    }

    /**
     * Whether {@link androidx.appsearch.app.GenericDocument.Builder#setNamespace(String)},
     * {@link androidx.appsearch.app.GenericDocument.Builder#setId(String)},
     * {@link androidx.appsearch.app.GenericDocument.Builder#setSchemaType(String)}, and
     * {@link androidx.appsearch.app.GenericDocument.Builder#clearProperty(String)}
     * should be enabled.
     */
    public static boolean enableGenericDocumentBuilderHiddenMethods() {
        return true;
    }

    /**
     * Whether
     * {@link androidx.appsearch.app.SetSchemaRequest.Builder #setSchemaTypeVisibilityForConfigs}
     * should be enabled.
     */
    public static boolean enableSetSchemaVisibleToConfigs() {
        return true;
    }

    /** Whether {@link androidx.appsearch.app.EnterpriseGlobalSearchSession} should be enabled. */
    public static boolean enableEnterpriseGlobalSearchSession() {
        return true;
    }

    /**
     * Whether {@link androidx.appsearch.app.AppSearchResult#RESULT_DENIED} and
     * {@link androidx.appsearch.app.AppSearchResult#RESULT_RATE_LIMITED} should be enabled.
     */
    public static boolean enableResultDeniedAndResultRateLimited() {
        return true;
    }

    /**
     * Whether {@link AppSearchSchema#getParentTypes()},
     * {@link AppSearchSchema.DocumentPropertyConfig#getIndexableNestedProperties()} and variants of
     * {@link AppSearchSchema.DocumentPropertyConfig.Builder#addIndexableNestedProperties(Collection)}}
     * should be enabled.
     */
    public static boolean enableGetParentTypesAndIndexableNestedProperties() {
        return true;
    }

    /** Whether the search parameter APIs should be enabled. */
    public static boolean enableSearchSpecSearchStringParameters() {
        return true;
    }

    /** Whether informational ranking expressions should be enabled. */
    public static boolean enableInformationalRankingExpressions() {
        return true;
    }

    /** Whether AppSearch manages blob files. */
    public static boolean enableAppSearchManageBlobFiles() {
        return true;
    }

    /** Whether empty batch result fix for enterprise GetDocuments should be enabled. */
    public static boolean enableEnterpriseEmptyBatchResultFix() {
        return true;
    }

    /** Whether AppSearch can create and use abstract syntax trees. */
    public static boolean enableAbstractSyntaxTrees() {
        return true;
    }

    /**
     * Whether additional builder copy constructors for
     * {@link androidx.appsearch.app.AppSearchSchema},
     * {@link androidx.appsearch.app.SetSchemaRequest}, {@link androidx.appsearch.app.SearchSpec},
     * {@link androidx.appsearch.app.JoinSpec}, {@link androidx.appsearch.app.AppSearchBatchResult},
     * and {@link androidx.appsearch.app.GetSchemaResponse} should be enabled.
     */
    public static boolean enableAdditionalBuilderCopyConstructors() {
        return true;
    }

    /**
     * Whether or not the AppSearch should keep track of replaces when calculating the document
     * limit or should call into Icing to get the current active document count when the limit is
     * reached.
     */
    public static boolean enableDocumentLimiterReplaceTracking() {
        return true;
    }

    /**
     * Whether the {@link androidx.appsearch.app.SearchSpec.Builder#addFilterDocumentIds} should be
     * enabled.
     */
    public static boolean enableSearchSpecFilterDocumentIds() {
        return true;
    }

    /** Whether the feature of the scorable property should be enabled. */
    public static boolean enableScorableProperty() {
        return true;
    }

    /**
     * Whether to wrap the parent types of a document in the corresponding
     * {@link androidx.appsearch.app.SearchResult}, instead of in
     * {@link androidx.appsearch.app.GenericDocument}.
     */
    public static boolean enableSearchResultParentTypes() {
        return true;
    }

    /**
     * Whether to enable compression threshold.
     */
    public static boolean enableCompressionThreshold() {
        return true;
    }

    /**
     * Whether to use a compression memlevel of 1.
     */
    public static boolean enableCompressionMemLevelOne() {
        return true;
    }

    /**
     * Whether {@link androidx.appsearch.app.AppSearchResult#RESULT_ABORTED} should be
     * enabled.
     */
    public static boolean enableResultAborted() {
        return true;
    }

    /**
     * Whether to batch put visibility documents.
     */
    public static boolean enableBatchPutVisibilityDocuments() {
        return true;
    }

    /**
     * Whether to enable retrying the critical section of initialization before resetting as a
     * last resort.
     */
    public static boolean enableInitializationRetriesBeforeReset() {
        return true;
    }


    /**
     * Whether to skip interacting with icing if the set schema call is a noop.
     */
    public static boolean enableEarlySetSchemaExit() {
        // TODO(b/436813583): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether to enable committing encrypted blobs with a DEK that AppSearch stores in the AiSeal
     * pVM.
     */
    public static boolean enableCommitEncryptedBlob() {
        return true;
    }

    /**
     * Whether to enable directly write to parcel for commit and remove blob response.
     */
    public static boolean enableDirectlyWriteCommitRemoveBlobResponse() {
        return true;
    }

    /**
     * Whether to enable deduping schema types' property definitions when storing
     * SchemaTypeConfigs in the schema store.
     */
    public static boolean enableSchemaDefinitionDeduping() {
        // TODO(b/448166747): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Controls whether a few minor improvements to Optimize and Index Merge are enabled:
     * * Whether there is an unnecessary PersistToDisk call in Optimize
     * * Whether there is an unnecessary PersistToDisk call in Index Merge
     * * Whether DocumentStore Optimize will create unnecessary status messages.
     */
    public static boolean enableOptimizeImprovements() {
        // TODO(b/455903084): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether delete propagation API should be enabled.
     *
     * <p>Note: delete propagation depends on qualified id join index v3 and soft index restoration.
     */
    public static boolean enableDeletePropagationRw() {
        // TODO(b/384947619): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether to enable wipe out document when an account is removed.
     */
    public static boolean enableSchemasWipeoutAccountPropertyPaths() {
        return true;
    }

    /**
     * Whether to enable indexing non existent parent qualified id in the join index.
     */
    public static boolean enableNonExistentQualifiedIdJoin() {
        return true;
    }

    /**
     * Whether {@link androidx.appsearch.app.SearchFeatures} and
     * {@link androidx.appsearch.app.RankingFeatures} related APIs should be enabled.
     */
    public static boolean enableSetSearchAndRankingFeature() {
        return true;
    }

    /**
     * Whether to enable client-side pagination.
     */
    public static boolean enableClientSidePagination() {
        // TODO(b/492234192): Enable this feature only after it rolls out to Nextfood in
        // platform and localstorage/SearchResultsImpl.java has been updated.
        return false;
    }

    /** Whether embedding approximate nearest neighbor should be enabled. */
    public static boolean enableEmbeddingApproximateNearestNeighbor() {
        return true;
    }

    /** Whether embedding pre-quantized data should be enabled. */
    public static boolean enableEmbeddingPreQuantizedData() {
        return true;
    }

    /** Whether to enable database stableness log in Icing. */
    public static boolean enableDatabaseStablenessLog() {
        return false;
    }

    /**
     * Whether incompatibility check when promoting a regular property to an account property
     * should be enabled.
     */
    public static boolean enableAccountPropertyIncompatibilityCheck() {
        // TODO(b/506060010): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Controls whether to release schema store cached proto after initialization.
     */
    public static boolean releaseSchemaCacheAfterInitialization() {
        // TODO(b/490448633): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Controls whether to remove schema store move assignment during schema store set schema.
     */
    public static boolean removeSchemaStoreMoveAssignment() {
        // TODO(b/521549968): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether to enable fine-grained index rebuilding when schema changes occur.
     */
    public static boolean enableFineGrainedIndexRebuild() {
        return true;
    }

    /**
     * Whether to unblock read requests during ANN index maintenance.
     */
    public static boolean enableReadDuringAnnMaintenance() {
        return true;
    }
    /** Whether to enable result states optimization. */
    public static boolean enableOptimizeResultStates() {
        // TODO(b/446719537): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /** Whether to enable the fix for index restoration critical error handling. */
    public static boolean enableIndexRestorationCriticalErrorHandlingFix() {
        // TODO(b/494334634): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /** Whether multi-certificate support in PackageIdentifier should be enabled. */
    public static boolean enablePackageIdentifierMultiCert() {
        return true;
    }

    /**
     * Whether multi-certificate apps indexing and visibility support for PWAs should be enabled.
     */
    public static boolean enableAppsIndexerPwaMultiCert() {
        return true;
    }

    /** Whether to enable AppSearch to use needsPersistType decided by Icing. */
    public static boolean enableUseNeedsPersistTypeFromIcing() {
        // TODO(b/417463182): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether Private Compute Core data encapsulation should be enabled.
     *
     * <p>PCC is a framework-side feature so this should remain false in Jetpack
     */
    public static boolean enablePccDataEncapsulation() {
        return false;
    }

    /** Whether to enable optimized scoring of 8-bit quantized embeddings in Icing. */
    public static boolean enableQuantizationScoringOptimization() {
        // TODO(b/520391841): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /** Whether to enable the fix for term index flush in Icing. */
    public static boolean enableIcingTermIndexFlushFix() {
        // TODO(b/439850795): Enable this once the fix is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether {@link androidx.appsearch.app.SetSchemaRequest#MANAGED_PROFILE_CALENDAR_ACCESS} and
     * {@link androidx.appsearch.app.SetSchemaRequest#MANAGED_PROFILE_SCREENSHOTS_ACCESS} should be
     * enabled in {@link androidx.appsearch.app.SetSchemaRequest.Builder
     * #addRequiredPermissionsForSchemaTypeVisibility}.
     */
    public static boolean enableManagedProfileCalendarScreenshots() {
        // TODO(b/573265642): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether to use the 2-stage Icing optimize (prepare under read lock, then swap under write
     * lock) instead of the single-stage optimize.
     */
    public static boolean enableUpgradableLockAndTwoStageOptimize() {
        // TODO(b/448657720): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether offline observers should be enabled.
     *
     * <p>This enables tracking of document changes in Icing, and the
     * {@link androidx.appsearch.app.ReadOnlyGlobalSearchSession#getDocumentChangesAsync} API.
     */
    public static boolean enableOfflineObservers() {
        // TODO(b/568469783): Enable this once the offline observers feature is ready.
        return false;
    }

    /**
     * Whether restricting schema visibility to callers from a package that present specific
     * attribution tags should be enabled.
     */
    public static boolean enableSchemaVisibleToPackageWithTags() {
        return true;
    }

    /**
     * Whether to truncate the document log and continue with partial data loss when encountering a
     * zero-filled entry during Icing document store recovery.
     */
    public static boolean enableHandleZeroFilledMagicRecovery() {
        // TODO(b/518301754): Enable this once the fix is rolled out to Nextfood in platform.
        return false;
    }

    /**
     * Whether to transliterate Hanzi characters to Pinyin during document indexing and
     * snippeting in Icing.
     */
    public static boolean enablePinyinTransliteration() {
        // TODO(b/475099184): Enable this once the feature is rolled out to Nextfood in platform.
        return false;
    }
}
