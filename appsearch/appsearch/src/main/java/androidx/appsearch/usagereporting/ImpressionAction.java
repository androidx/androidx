/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.appsearch.usagereporting;

import androidx.annotation.RequiresFeature;
import androidx.appsearch.annotation.CanIgnoreReturnValue;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.AppSearchSchema.StringPropertyConfig;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.Features;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * {@link ImpressionAction} is a built-in AppSearch document type that contains different metrics.
 * Clients can report the user's impression actions on a {@link androidx.appsearch.app.SearchResult}
 * document.
 * <ul>
 *     <li>Different from {@link androidx.appsearch.usagereporting.ClickAction}, impression action
 *     means the user showed impression and took actions (other than click) on the result document,
 *     such as hovering the result preview.
 *     <li>If the user clicked on the result document, then it is recommended to use
 *     {@link androidx.appsearch.usagereporting.ClickAction} instead. Still the caller can decide to
 *     report both {@link androidx.appsearch.usagereporting.ClickAction} and
 *     {@link ImpressionAction} for a single result document at the same time, depending on their
 *     use cases for the action signals (e.g. boost ranking).
 * </ul>
 *
 * <p>In order to use this document type, the client must explicitly set this schema type via
 * {@link androidx.appsearch.app.SetSchemaRequest.Builder#addDocumentClasses}.
 *
 * <p>Impression actions can be used as signals to boost ranking via
 * {@link androidx.appsearch.app.JoinSpec} API in future search requests.
 *
 * <p>Since {@link ImpressionAction} is an AppSearch document, the client can handle deletion via
 * {@link androidx.appsearch.app.AppSearchSession#removeAsync} or document time-to-live (TTL). The
 * default TTL is 60 days.
 */
// In ImpressionAction document, there is a joinable property "referencedQualifiedId" for reporting
// the qualified id of the document that the user was impressed with. The client can create personal
// navboost with impression action signals by join query with this property. Therefore,
// ImpressionAction document class requires join feature.
@RequiresFeature(
        enforcement = "androidx.appsearch.app.Features#isFeatureSupported",
        name = Features.JOIN_SPEC_AND_QUALIFIED_ID)
@Document(name = "builtin:ImpressionAction")
@ExperimentalAppSearchApi
public class ImpressionAction extends TakenAction {
    @Document.StringProperty(indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES)
    private final @Nullable String mQuery;

    @Document.StringProperty(joinableValueType =
            StringPropertyConfig.JOINABLE_VALUE_TYPE_QUALIFIED_ID)
    private final @Nullable String mReferencedQualifiedId;

    @Document.LongProperty
    private final int mResultRankInBlock;

    @Document.LongProperty
    private final int mResultRankGlobal;

    /**
     * Constructs an {@link ImpressionAction} from a {@link Builder}.
     *
     * @param builder The builder to construct the {@link ImpressionAction} from.
     */
    ImpressionAction(@NonNull Builder builder) {
        super(builder.mTakenActionBuilder);
        mQuery = builder.mQuery;
        mReferencedQualifiedId = builder.mReferencedQualifiedId;
        mResultRankInBlock = builder.mResultRankInBlock;
        mResultRankGlobal = builder.mResultRankGlobal;
    }

    /**
     * Constructs an {@link ImpressionAction} by copying existing values from the given
     * {@link ImpressionAction}.
     *
     * @param impressionAction An existing {@link ImpressionAction} object to copy fields from.
     */
    public ImpressionAction(@NonNull ImpressionAction impressionAction) {
        super(Preconditions.checkNotNull(impressionAction));
        mQuery = impressionAction.mQuery;
        mReferencedQualifiedId = impressionAction.mReferencedQualifiedId;
        mResultRankInBlock = impressionAction.mResultRankInBlock;
        mResultRankGlobal = impressionAction.mResultRankGlobal;
    }

    /**
     * Returns the user-entered search input (without any operators or rewriting) that yielded the
     * {@link androidx.appsearch.app.SearchResult} which impressed the user.
     */
    public @Nullable String getQuery() {
        return mQuery;
    }

    /**
     * Returns the qualified id of the {@link androidx.appsearch.app.SearchResult} document that
     * impressed the user.
     *
     * <p>A qualified id is a string generated by package, database, namespace, and document id. See
     * {@link androidx.appsearch.util.DocumentIdUtil#createQualifiedId(String,String,String,String)}
     * for more details.
     */
    public @Nullable String getReferencedQualifiedId() {
        return mReferencedQualifiedId;
    }

    /**
     * Returns the rank of the {@link androidx.appsearch.app.SearchResult} document among the
     * user-defined block.
     *
     * <p>The client can define its own custom definition for block, e.g. corpus name, group, etc.
     *
     * <p>For example, a client defines the block as corpus, and AppSearch returns 5 documents with
     * corpus = ["corpus1", "corpus1", "corpus2", "corpus3", "corpus2"]. Then the block ranks of
     * them = [1, 2, 1, 1, 2].
     *
     * <p>If the client is not presenting the results in multiple blocks, they should set this value
     * to match {@link #getResultRankGlobal}.
     *
     * <p>If unset, then the block rank of the {@link androidx.appsearch.app.SearchResult} document
     * will be set to -1 to mark invalid.
     */
    public int getResultRankInBlock() {
        return mResultRankInBlock;
    }

    /**
     * Returns the global rank of the {@link androidx.appsearch.app.SearchResult} document.
     *
     * <p>Global rank reflects the order of {@link androidx.appsearch.app.SearchResult} documents
     * returned by AppSearch.
     *
     * <p>For example, AppSearch returns 2 pages with 10 {@link androidx.appsearch.app.SearchResult}
     * documents for each page. Then the global ranks of them will be 1 to 10 for the first page,
     * and 11 to 20 for the second page.
     *
     * <p>If unset, then the global rank of the {@link androidx.appsearch.app.SearchResult} document
     * will be set to -1 to mark invalid.
     */
    public int getResultRankGlobal() {
        return mResultRankGlobal;
    }

    /** Builder for {@link ImpressionAction}. */
    @Document.BuilderProducer
    public static final class Builder {
        private final TakenAction.Builder mTakenActionBuilder;
        private String mQuery;
        private String mReferencedQualifiedId;
        private int mResultRankInBlock;
        private int mResultRankGlobal;

        /**
         * Constructor for {@link ImpressionAction.Builder}.
         *
         * <p>The {@link TakenAction.ActionType} for the Document returned from
         * {@link TakenAction#getActionType()} will be
         * {@link TakenAction#ACTION_TYPE_IMPRESSION}.
         *
         * @param namespace             Namespace for the Document. See {@link Document.Namespace}.
         * @param id                    Unique identifier for the Document. See {@link Document.Id}.
         * @param actionTimestampMillis The timestamp when the user took the action, in milliseconds
         *                              since Unix epoch.
         */
        public Builder(@NonNull String namespace, @NonNull String id, long actionTimestampMillis) {
            this(namespace, id, actionTimestampMillis, TakenAction.ACTION_TYPE_IMPRESSION);
        }

        /**
         * Constructs {@link ImpressionAction.Builder} by copying existing values from the given
         * {@link ImpressionAction}.
         *
         * @param impressionAction an existing {@link ImpressionAction} object.
         */
        public Builder(@NonNull ImpressionAction impressionAction) {
            mTakenActionBuilder =
                    new TakenAction.Builder(Preconditions.checkNotNull(impressionAction));
            mQuery = impressionAction.getQuery();
            mReferencedQualifiedId = impressionAction.getReferencedQualifiedId();
            mResultRankInBlock = impressionAction.getResultRankInBlock();
            mResultRankGlobal = impressionAction.getResultRankGlobal();
        }

        /**
         * Constructor for {@link ImpressionAction.Builder}.
         *
         * <p>It is required by {@link Document.BuilderProducer}.
         *
         * @param namespace             Namespace for the Document. See {@link Document.Namespace}.
         * @param id                    Unique identifier for the Document. See {@link Document.Id}.
         * @param actionTimestampMillis The timestamp when the user took the action, in milliseconds
         *                              since Unix epoch.
         * @param actionType            Action type enum for the Document. See
         *                              {@link TakenAction.ActionType}.
         */
        Builder(@NonNull String namespace, @NonNull String id, long actionTimestampMillis,
                @TakenAction.ActionType int actionType) {
            mTakenActionBuilder =
                    new TakenAction.Builder(namespace, id, actionTimestampMillis, actionType);

            // Default for unset result rank fields. Since negative number is invalid for ranking,
            // -1 is used as an unset value and AppSearch will ignore it.
            mResultRankInBlock = -1;
            mResultRankGlobal = -1;
        }

        /**
         * Sets the time-to-live (TTL) of the {@link TakenAction} document as a duration in
         * milliseconds.
         *
         * <p>The document will be automatically deleted when the TTL expires (since
         * {@link TakenAction#getActionTimestampMillis()}).
         *
         * <p>The default TTL for {@link TakenAction} document is 60 days.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.TtlMillis} for more information on
         * TTL.
         */
        @CanIgnoreReturnValue
        public @NonNull Builder setDocumentTtlMillis(long documentTtlMillis) {
            mTakenActionBuilder.setDocumentTtlMillis(documentTtlMillis);
            return this;
        }

        /**
         * Sets the user-entered search input (without any operators or rewriting) that yielded
         * the {@link androidx.appsearch.app.SearchResult} which impressed the user.
         */
        @CanIgnoreReturnValue
        public @NonNull Builder setQuery(@Nullable String query) {
            mQuery = query;
            return this;
        }

        /**
         * Sets the qualified id of the {@link androidx.appsearch.app.SearchResult} document that
         * the user takes action on.
         *
         * <p>A qualified id is a string generated by package, database, namespace, and document id.
         * See {@link androidx.appsearch.util.DocumentIdUtil#createQualifiedId(
         * String,String,String,String)} for more details.
         */
        @CanIgnoreReturnValue
        public @NonNull Builder setReferencedQualifiedId(@Nullable String referencedQualifiedId) {
            mReferencedQualifiedId = referencedQualifiedId;
            return this;
        }

        /**
         * Sets the rank of the {@link androidx.appsearch.app.SearchResult} document among the
         * user-defined block.
         *
         * @see ImpressionAction#getResultRankInBlock
         */
        @CanIgnoreReturnValue
        public @NonNull Builder setResultRankInBlock(int resultRankInBlock) {
            mResultRankInBlock = resultRankInBlock;
            return this;
        }

        /**
         * Sets the global rank of the {@link androidx.appsearch.app.SearchResult} document.
         *
         * @see ImpressionAction#getResultRankGlobal
         */
        @CanIgnoreReturnValue
        public @NonNull Builder setResultRankGlobal(int resultRankGlobal) {
            mResultRankGlobal = resultRankGlobal;
            return this;
        }

        /** Builds an {@link ImpressionAction}. */
        public @NonNull ImpressionAction build() {
            return new ImpressionAction(this);
        }
    }
}
