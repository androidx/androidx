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

import androidx.appsearch.annotation.CanIgnoreReturnValue;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.AppSearchSchema.StringPropertyConfig;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * {@link SearchAction} is a built-in AppSearch document type that contains different metrics.
 * <ul>
 *     <li>Clients can report the user's search actions.
 *     <li>Usually {@link SearchAction} is reported together with {@link ClickAction}, since the
 *     user clicks on {@link androidx.appsearch.app.SearchResult} documents after searching.
 * </ul>
 *
 * <p>In order to use this document type, the client must explicitly set this schema type via
 * {@link androidx.appsearch.app.SetSchemaRequest.Builder#addDocumentClasses}.
 *
 * <p>Since {@link SearchAction} is an AppSearch document, the client can handle deletion via
 * {@link androidx.appsearch.app.AppSearchSession#removeAsync} or document time-to-live (TTL). The
 * default TTL is 60 days.
 */
@Document(name = "builtin:SearchAction")
@ExperimentalAppSearchApi
public class SearchAction extends TakenAction {
    @Document.StringProperty(indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES)
    private final @Nullable String mQuery;

    @Document.LongProperty
    private final int mFetchedResultCount;

    /**
     * Constructs a {@link SearchAction} from a {@link Builder}.
     *
     * @param builder The builder to construct the {@link SearchAction} from.
     */
    SearchAction(@NonNull Builder builder) {
        super(builder.mTakenActionBuilder);
        mQuery = builder.mQuery;
        mFetchedResultCount = builder.mFetchedResultCount;
    }

    /**
     * Constructs a {@link SearchAction} by copying existing values from the given
     * {@link SearchAction}.
     *
     * @param searchAction An existing {@link SearchAction} object to copy fields from.
     */
    public SearchAction(@NonNull SearchAction searchAction) {
        super(Preconditions.checkNotNull(searchAction));
        mQuery = searchAction.mQuery;
        mFetchedResultCount = searchAction.mFetchedResultCount;
    }

    /** Returns the user-entered search input (without any operators or rewriting). */
    public @Nullable String getQuery() {
        return mQuery;
    }

    /**
     * Returns total number of results fetched from AppSearch by the client in this
     * {@link SearchAction}.
     *
     * <p>If unset, then it will be set to -1 to mark invalid.
     */
    public int getFetchedResultCount() {
        return mFetchedResultCount;
    }

    /** Builder for {@link SearchAction}. */
    @Document.BuilderProducer
    public static final class Builder {
        private final TakenAction.Builder mTakenActionBuilder;
        private String mQuery;
        private int mFetchedResultCount;

        /**
         * Constructor for {@link SearchAction.Builder}.
         *
         * <p>The {@link TakenAction.ActionType} for the Document returned from
         * {@link TakenAction#getActionType()} will be {@link TakenAction#ACTION_TYPE_SEARCH}.
         *
         * @param namespace             Namespace for the Document. See {@link Document.Namespace}.
         * @param id                    Unique identifier for the Document. See {@link Document.Id}.
         * @param actionTimestampMillis The timestamp when the user took the action, in milliseconds
         *                              since Unix epoch.
         */
        public Builder(@NonNull String namespace, @NonNull String id, long actionTimestampMillis) {
            this(namespace, id, actionTimestampMillis, TakenAction.ACTION_TYPE_SEARCH);
        }

        /**
         * Constructor for {@link SearchAction.Builder} with all the existing values.
         *
         * @param searchAction an existing {@link SearchAction} object.
         */
        public Builder(@NonNull SearchAction searchAction) {
            mTakenActionBuilder = new TakenAction.Builder(Preconditions.checkNotNull(searchAction));
            mQuery = searchAction.getQuery();
            mFetchedResultCount = searchAction.getFetchedResultCount();
        }

        /**
         * Constructor for {@link SearchAction.Builder}.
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

            // Default for unset fetchedResultCount. Since negative number is invalid for fetched
            // result count, -1 is used as an unset value and AppSearch will ignore it.
            mFetchedResultCount = -1;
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

        /** Sets the user-entered search input (without any operators or rewriting). */
        @CanIgnoreReturnValue
        public @NonNull Builder setQuery(@Nullable String query) {
            mQuery = query;
            return this;
        }

        /**
         * Sets total number of results fetched from AppSearch by the client in this
         * {@link SearchAction}.
         *
         * @see SearchAction#getFetchedResultCount
         */
        @CanIgnoreReturnValue
        public @NonNull Builder setFetchedResultCount(int fetchedResultCount) {
            mFetchedResultCount = fetchedResultCount;
            return this;
        }

        /** Builds a {@link SearchAction}. */
        public @NonNull SearchAction build() {
            return new SearchAction(this);
        }
    }
}
