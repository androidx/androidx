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

package androidx.appsearch.flags;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;

public class FlagsTest {
    @Test
    public void testFlagValue_enableSafeParcelable2() {
        assertThat(Flags.FLAG_ENABLE_SAFE_PARCELABLE_2).isEqualTo(
                "com.android.appsearch.flags.enable_safe_parcelable_2");
    }

    @Test
    public void testFlagValue_enableListFilterHasPropertyFunction() {
        assertThat(Flags.FLAG_ENABLE_LIST_FILTER_HAS_PROPERTY_FUNCTION).isEqualTo(
                "com.android.appsearch.flags.enable_list_filter_has_property_function");
    }

    @Test
    public void testFlagValue_enableGroupingTypePerSchema() {
        assertThat(Flags.FLAG_ENABLE_GROUPING_TYPE_PER_SCHEMA).isEqualTo(
                "com.android.appsearch.flags.enable_grouping_type_per_schema");
    }

    @Test
    public void testFlagValue_enableGenericDocumentCopyConstructor() {
        assertThat(Flags.FLAG_ENABLE_GENERIC_DOCUMENT_COPY_CONSTRUCTOR).isEqualTo("com.android"
                + ".appsearch.flags.enable_generic_document_copy_constructor");
    }

    @Test
    public void testFlagValue_enableSearchSpecFilterProperties() {
        assertThat(Flags.FLAG_ENABLE_SEARCH_SPEC_FILTER_PROPERTIES).isEqualTo(
                "com.android.appsearch.flags.enable_search_spec_filter_properties");
    }

    @Test
    public void testFlagValue_enableSearchSpecSetSearchSourceLogTag() {
        assertThat(Flags.FLAG_ENABLE_SEARCH_SPEC_SET_SEARCH_SOURCE_LOG_TAG).isEqualTo(
                "com.android.appsearch.flags.enable_search_spec_set_search_source_log_tag");
    }

    @Test
    public void testFlagValue_enableSetSchemaVisibleToConfigs() {
        assertThat(Flags.FLAG_ENABLE_SET_SCHEMA_VISIBLE_TO_CONFIGS).isEqualTo("com"
                + ".android.appsearch.flags.enable_set_schema_visible_to_configs");
    }

    @Test
    public void testFlagValue_enablePutDocumentsRequestAddTakenActions() {
        assertThat(Flags.FLAG_ENABLE_PUT_DOCUMENTS_REQUEST_ADD_TAKEN_ACTIONS).isEqualTo(
                "com.android.appsearch.flags.enable_put_documents_request_add_taken_actions");
    }

    @Test
    public void testFlagValue_enableGenericDocumentBuilderHiddenMethods() {
        assertThat(Flags.FLAG_ENABLE_GENERIC_DOCUMENT_BUILDER_HIDDEN_METHODS).isEqualTo("com"
                + ".android.appsearch.flags.enable_generic_document_builder_hidden_methods");
    }

    @Test
    public void testFlagValue_enableSetPubliclyVisibleSchema() {
        assertThat(Flags.FLAG_ENABLE_SET_PUBLICLY_VISIBLE_SCHEMA)
                .isEqualTo(
                        "com.android.appsearch.flags.enable_set_publicly_visible_schema");
    }

    @Test
    public void testFlagValue_enableEnterpriseGlobalSearchSession() {
        assertThat(Flags.FLAG_ENABLE_ENTERPRISE_GLOBAL_SEARCH_SESSION)
                .isEqualTo("com.android.appsearch.flags.enable_enterprise_global_search_session");
    }

    @Test
    public void testFlagValue_enableResultDeniedAndResultRateLimited() {
        assertThat(Flags.FLAG_ENABLE_RESULT_DENIED_AND_RESULT_RATE_LIMITED)
                .isEqualTo(
                        "com.android.appsearch.flags.enable_result_denied_and_result_rate_limited");
    }

    @Test
    public void testFlagValue_enableGetParentTypesAndIndexableNestedProperties() {
        assertThat(Flags.FLAG_ENABLE_GET_PARENT_TYPES_AND_INDEXABLE_NESTED_PROPERTIES)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".enable_get_parent_types_and_indexable_nested_properties");
    }

    @Test
    public void testFlagValue_enableSearchSpecSearchStringParameters() {
        assertThat(Flags.FLAG_ENABLE_SEARCH_SPEC_SEARCH_STRING_PARAMETERS)
                .isEqualTo(
                        "com.android.appsearch.flags.enable_search_spec_search_string_parameters");
    }

    @Test
    public void testFlagValue_enableInformationalRankingExpressions() {
        assertThat(Flags.FLAG_ENABLE_INFORMATIONAL_RANKING_EXPRESSIONS)
                .isEqualTo("com.android.appsearch.flags.enable_informational_ranking_expressions");
    }

    @Test
    public void testFlagValue_enableEnterpriseEmptyBatchResultFix() {
        assertThat(Flags.FLAG_ENABLE_ENTERPRISE_EMPTY_BATCH_RESULT_FIX)
                .isEqualTo("com.android.appsearch.flags.enable_enterprise_empty_batch_result_fix");
    }

    @Test
    public void testFlagValue_enableAbstractSyntaxTree() {
        assertThat(Flags.FLAG_ENABLE_ABSTRACT_SYNTAX_TREES)
                .isEqualTo("com.android.appsearch.flags"
                        + ".enable_abstract_syntax_trees");
    }

    @Test
    public void testFlagValue_enableAdditionalBuilderCopyConstructors() {
        assertThat(Flags.FLAG_ENABLE_ADDITIONAL_BUILDER_COPY_CONSTRUCTORS)
                .isEqualTo(
                        "com.android.appsearch.flags.enable_additional_builder_copy_constructors");
    }

    @Test
    public void testFlagValue_enableSearchSpecFilterDocumentIds() {
        assertThat(Flags.FLAG_ENABLE_SEARCH_SPEC_FILTER_DOCUMENT_IDS).isEqualTo(
                "com.android.appsearch.flags.enable_search_spec_filter_document_ids");
    }

    @Test
    public void testFlagValue_enableScorableSchemaProperty() {
        assertThat(Flags.FLAG_ENABLE_SCORABLE_PROPERTY)
                .isEqualTo("com.android.appsearch.flags.enable_scorable_property");
    }

    @Test
    public void testFlagValue_enableSearchResultParentTypes() {
        assertThat(Flags.FLAG_ENABLE_SEARCH_RESULT_PARENT_TYPES)
                .isEqualTo(
                        "com.android.appsearch.flags.enable_search_result_parent_types");
    }

    @Test
    public void testFlagValue_enableAppSearchManageBlobFiles() {
        assertThat(Flags.FLAG_ENABLE_APP_SEARCH_MANAGE_BLOB_FILES)
                .isEqualTo("com.android.appsearch.flags.enable_app_search_manage_blob_files");
    }

    @Test
    public void testFlagValue_enableCompressionThreshold() {
        assertThat(Flags.FLAG_ENABLE_COMPRESSION_THRESHOLD)
                .isEqualTo("com.android.appsearch.flags.enable_compression_threshold");
    }

    @Test
    public void testFlagValue_enableResultAborted() {
        assertThat(Flags.FLAG_ENABLE_RESULT_ABORTED)
                .isEqualTo("com.android.appsearch.flags.enable_result_aborted");
    }

    @Test
    public void testFlagValue_enableInitializationRetriesBeforeReset() {
        assertThat(Flags.FLAG_ENABLE_INITIALIZATION_RETRIES_BEFORE_RESET)
                .isEqualTo(
                        "com.android.appsearch.flags.enable_initialization_retries_before_reset");
    }

    @Test
    public void testFlagValue_enableEarlySetSchemaExit() {
        assertThat(Flags.FLAG_ENABLE_EARLY_SET_SCHEMA_EXIT)
                .isEqualTo("com.android.appsearch.flags.enable_early_set_schema_exit");
    }

    @Test
    public void testFlagValue_enableOptimizeImprovements() {
        assertThat(Flags.FLAG_ENABLE_OPTIMIZE_IMPROVEMENTS).isEqualTo(
                "com.android.appsearch.flags.enable_optimize_improvements");
    }

    @Test
    public void testFlagValue_enableDeletePropagationRw() {
        assertThat(Flags.FLAG_ENABLE_DELETE_PROPAGATION_RW)
                .isEqualTo("com.android.appsearch.flags.enable_delete_propagation_rw");
    }

    @Test
    public void testFlagValue_enableNonExistentQualifiedIdJoin() {
        assertThat(Flags.FLAG_ENABLE_NON_EXISTENT_QUALIFIED_ID_JOIN)
                .isEqualTo("com.android.appsearch.flags.enable_non_existent_qualified_id_join");
    }

    @Test
    public void testFlagValue_enableSchemaDefinitionDeduping() {
        assertThat(Flags.FLAG_ENABLE_SCHEMA_DEFINITION_DEDUPING)
                .isEqualTo("com.android.appsearch.flags.enable_schema_definition_deduping");
    }

    @Test
    public void testFlagValue_enableClientSidePagination() {
        assertThat(Flags.FLAG_ENABLE_CLIENT_SIDE_PAGINATION)
                .isEqualTo("com.android.appsearch.flags.enable_client_side_pagination");
    }

    @Test
    public void testFlagValue_enableEmbeddingApproximateNearestNeighbor() {
        assertThat(Flags.FLAG_ENABLE_EMBEDDING_APPROXIMATE_NEAREST_NEIGHBOR)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".enable_embedding_approximate_nearest_neighbor");
    }

    @Test
    public void testFlagValue_enableEmbeddingPreQuantizedData() {
        assertThat(Flags.FLAG_ENABLE_EMBEDDING_PRE_QUANTIZED_DATA)
                .isEqualTo("com.android.appsearch.flags.enable_embedding_pre_quantized_data");
    }

    @Test
    public void testFlagValue_enableDatabaseStablenessLog() {
        assertThat(Flags.FLAG_ENABLE_DATABASE_STABLENESS_LOG)
                .isEqualTo("com.android.appsearch.flags.enable_database_stableness_log");
    }

    @Test
    public void testFlagValue_enableAccountPropertyIncompatibilityCheck() {
        assertThat(Flags.FLAG_ENABLE_ACCOUNT_PROPERTY_INCOMPATIBILITY_CHECK)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".enable_account_property_incompatibility_check");
    }

    @Test
    public void testFlagValue_releaseSchemaCacheAfterInitialization() {
        assertThat(Flags.FLAG_RELEASE_SCHEMA_CACHE_AFTER_INITIALIZATION)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".release_schema_cache_after_initialization");
    }

    @Test
    public void testFlagValue_removeSchemaStoreMoveAssignment() {
        assertThat(Flags.FLAG_REMOVE_SCHEMA_STORE_MOVE_ASSIGNMENT)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".remove_schema_store_move_assignment");
    }

    @Test
    public void testFlagValue_enableFineGrainedIndexRebuild() {
        assertThat(Flags.FLAG_ENABLE_FINE_GRAINED_INDEX_REBUILD)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".enable_fine_grained_index_rebuild");
    }

    @Test
    public void testFlagValue_enableReadDuringAnnMaintenance() {
        assertThat(Flags.FLAG_ENABLE_READ_DURING_ANN_MAINTENANCE)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".enable_read_during_ann_maintenance");
    }

    @Test
    public void testFlagValue_enableOptimizeResultStates() {
        assertThat(Flags.FLAG_ENABLE_OPTIMIZE_RESULT_STATES)
                .isEqualTo("com.android.appsearch.flags.enable_optimize_result_states");
    }

    @Test
    public void testFlagValue_enableIndexRestorationCriticalErrorHandlingFix() {
        assertThat(Flags.FLAG_ENABLE_INDEX_RESTORATION_CRITICAL_ERROR_HANDLING_FIX)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".enable_index_restoration_critical_error_handling_fix");
    }

    @Test
    public void testFlagValue_enablePackageIdentifierMultiCert() {
        assertThat(Flags.FLAG_ENABLE_PACKAGE_IDENTIFIER_MULTI_CERT)
                .isEqualTo("com.android.appsearch.flags.enable_package_identifier_multi_cert");
    }

    @Test
    public void testFlagValue_enableAppsIndexerPwaMultiCert() {
        assertThat(Flags.FLAG_ENABLE_APPS_INDEXER_PWA_MULTI_CERT)
                .isEqualTo("com.android.appsearch.flags.enable_apps_indexer_pwa_multi_cert");
    }

    @Test
    public void testFlagValue_enableUseNeedsPersistTypeFromIcing() {
        assertThat(Flags.FLAG_ENABLE_USE_NEEDS_PERSIST_TYPE_FROM_ICING)
                .isEqualTo("com.android.appsearch.flags.enable_use_needs_persist_type_from_icing");
    }

    @Test
    public void testFlagValue_enablePccDataEncapsulation() {
        assertThat(Flags.FLAG_ENABLE_PCC_DATA_ENCAPSULATION)
                .isEqualTo(
                        "com.android.appsearch.flags.enable_pcc_data_encapsulation");
    }

    @Test
    public void testFlagValue_enableQuantizationScoringOptimization() {
        assertThat(Flags.FLAG_ENABLE_QUANTIZATION_SCORING_OPTIMIZATION)
                .isEqualTo("com.android.appsearch.flags.enable_quantization_scoring_optimization");
    }

    @Test
    public void testFlagValue_enableIcingTermIndexFlushFix() {
        assertThat(Flags.FLAG_ENABLE_ICING_TERM_INDEX_FLUSH_FIX)
                .isEqualTo("com.android.appsearch.flags.enable_icing_term_index_flush_fix");
    }

    @Test
    public void testFlagValue_enableManagedProfileCalendarScreenshots() {
        assertThat(Flags.FLAG_ENABLE_MANAGED_PROFILE_CALENDAR_SCREENSHOTS)
                .isEqualTo(
                        "com.android.appsearch.flags"
                                + ".enable_managed_profile_calendar_screenshots");
    }

    @Test
    public void testFlagValue_enableUpgradableLockAndTwoStageOptimize() {
        assertThat(Flags.FLAG_ENABLE_UPGRADABLE_LOCK_AND_TWO_STAGE_OPTIMIZE)
                .isEqualTo("com.android.appsearch.flags."
                        + "enable_upgradable_lock_and_two_stage_optimize");
    }

    @Test
    public void testFlagValue_enableSchemaVisibleToPackageWithTags() {
        assertThat(Flags.FLAG_ENABLE_SCHEMA_VISIBLE_TO_PACKAGE_WITH_TAGS)
                .isEqualTo("com.android.appsearch.flags."
                        + "enable_schema_visible_to_package_with_tags");
    }

    @Test
    public void testFlagValue_enableHandleZeroFilledMagicRecovery() {
        assertThat(Flags.FLAG_ENABLE_HANDLE_ZERO_FILLED_MAGIC_RECOVERY)
                .isEqualTo("com.android.appsearch.flags."
                        + "enable_handle_zero_filled_magic_recovery");
    }

    @Test
    public void testFlagValue_enablePinyinTransliteration() {
        assertThat(Flags.FLAG_ENABLE_PINYIN_TRANSLITERATION)
                .isEqualTo("com.android.appsearch.flags.enable_pinyin_transliteration");
    }
}
