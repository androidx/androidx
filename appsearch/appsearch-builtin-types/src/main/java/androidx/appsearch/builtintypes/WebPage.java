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

package androidx.appsearch.builtintypes;

import static androidx.appsearch.app.AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_EXACT_TERMS;

import androidx.annotation.OptIn;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * AppSearch document representing a {@link WebPage} entity.
 *
 * <p>See <a href="https://schema.org/WebPage">https://schema.org/WebPage</a> for more context.
 */
@Document(name = WebPage.SCHEMA_NAME)
public class WebPage extends Thing {

    // DO NOT CHANGE since it will alter schema definition
    public static final String SCHEMA_NAME = "builtin:WebPage";

    @Document.DocumentProperty
    private final @Nullable ImageObject mFavicon;

    @ExperimentalAppSearchApi
    @Document.StringProperty(indexingType = INDEXING_TYPE_EXACT_TERMS)
    private final @Nullable String mSource;

    /**
     * Constructor for {@link WebPage}.
     *
     * @param builder The builder to construct the {@link WebPage} from.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    WebPage(@NonNull Builder builder) {
        super(builder.mThingBuilder);
        mFavicon = builder.mFavicon;
        mSource = builder.mSource;
    }

    /**
     * Copy constructor for {@link WebPage}.
     *
     * @param webPage The existing {@link WebPage} to copy values from.
     */
    @ExperimentalAppSearchApi
    public WebPage(@NonNull WebPage webPage) {
        super(Preconditions.checkNotNull(webPage));
        mFavicon = webPage.mFavicon;
        mSource = webPage.mSource;
    }

    /**
     * Returns a favicon that represents the web page.
     */
    public @Nullable ImageObject getFavicon() {
        return mFavicon;
    }

    /**
     * Returns the source of how the web page was accessed in CamelCase. (e.g. Tab,
     * {@code CustomTab})
     */
    @ExperimentalAppSearchApi
    public @Nullable String getSource() {
        return mSource;
    }

    /** Builder for {@link WebPage}. */
    @Document.BuilderProducer
    public static final class Builder {
        private final Thing.Builder mThingBuilder;
        private ImageObject mFavicon;
        @ExperimentalAppSearchApi
        private String mSource;

        /**
         * Constructs {@link WebPage.Builder} with given {@code namespace} and {@code id}
         *
         * @param namespace Namespace for the Document. See
         *                  {@link Document.Namespace}.
         * @param id        Unique identifier for the Document. See {@link Document.Id}.
         */
        public Builder(@NonNull String namespace, @NonNull String id) {
            mThingBuilder = new Thing.Builder(namespace, id);
        }

        /**
         * Constructs {@link WebPage.Builder} from existing values in given {@link WebPage}.
         *
         * @param webPage The existing {@link WebPage} to copy values from.
         */
        @OptIn(markerClass = ExperimentalAppSearchApi.class)
        public Builder(@NonNull WebPage webPage) {
            mThingBuilder = new Thing.Builder(Preconditions.checkNotNull(webPage));
            mFavicon = webPage.getFavicon();
            mSource = webPage.getSource();
        }

        /**
         * Sets the user-provided opaque document score of the current AppSearch document, which can
         * be used for ranking using
         * {@link androidx.appsearch.app.SearchSpec.RankingStrategy#RANKING_STRATEGY_DOCUMENT_SCORE}.
         *
         * <p>See {@link Document.Score} for more information on score.
         */
        @SuppressWarnings("MissingGetterMatchingBuilder")
        public @NonNull Builder setDocumentScore(int documentScore) {
            mThingBuilder.setDocumentScore(documentScore);
            return this;
        }

        /**
         * Sets the creation timestamp of the current AppSearch entity, in milliseconds using the
         * {@link System#currentTimeMillis()} time base.
         *
         * <p>This timestamp refers to the creation time of the AppSearch entity, not when the
         * document is written into AppSearch.
         *
         * <p>If not set, then the current timestamp will be used.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.CreationTimestampMillis} for more
         * information on creation timestamp.
         */
        @SuppressWarnings("MissingGetterMatchingBuilder")
        public @NonNull Builder setCreationTimestampMillis(long creationTimestampMillis) {
            mThingBuilder.setCreationTimestampMillis(creationTimestampMillis);
            return this;
        }

        /**
         * Sets the time-to-live (TTL) of the current AppSearch document as a duration in
         * milliseconds.
         *
         * <p>The document will be automatically deleted when the TTL expires.
         *
         * <p>If not set, then the document will never expire.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.TtlMillis} for more information on
         * TTL.
         */
        @SuppressWarnings("MissingGetterMatchingBuilder")
        public @NonNull Builder setDocumentTtlMillis(long documentTtlMillis) {
            mThingBuilder.setDocumentTtlMillis(documentTtlMillis);
            return this;
        }

        /** Sets the name of the item. */
        public @NonNull Builder setName(@Nullable String name) {
            mThingBuilder.setName(name);
            return this;
        }

        /** Adds an alias for the item. */
        public @NonNull Builder addAlternateName(@NonNull String alternateName) {
            mThingBuilder.addAlternateName(alternateName);
            return this;
        }

        /** Sets a list of aliases for the item. */
        public @NonNull Builder setAlternateNames(@Nullable List<String> alternateNames) {
            mThingBuilder.setAlternateNames(alternateNames);
            return this;
        }

        /** Clears the aliases for the item. */
        public @NonNull Builder clearAlternateNames() {
            mThingBuilder.clearAlternateNames();
            return this;
        }

        /** Sets a description of the item. */
        public @NonNull Builder setDescription(@Nullable String description) {
            mThingBuilder.setDescription(description);
            return this;
        }

        /** Sets an image of the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setImage(@Nullable String image) {
            mThingBuilder.setImage(image);
            return this;
        }

        /** Sets the URL of the item. */
        public @NonNull Builder setUrl(@Nullable String url) {
            mThingBuilder.setUrl(url);
            return this;
        }

        /** Adds a potential action for the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder addPotentialAction(@NonNull PotentialAction potentialAction) {
            mThingBuilder.addPotentialAction(potentialAction);
            return this;
        }

        /** Sets a list of potential actions for the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setPotentialActions(
                @Nullable List<PotentialAction> potentialActions) {
            mThingBuilder.setPotentialActions(potentialActions);
            return this;
        }

        /** Clears the potential actions for the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder clearPotentialActions() {
            mThingBuilder.clearPotentialActions();
            return this;
        }

        /**
         * Sets the favicon that represents the web page.
         */
        public @NonNull Builder setFavicon(@Nullable ImageObject favicon) {
            mFavicon = favicon;
            return this;
        }

        /**
         * Sets the source of how the web page was accessed in CamelCase. (e.g. Tab,
         * {@code CustomTab})
         */
        @ExperimentalAppSearchApi
        public @NonNull Builder setSource(@Nullable String type) {
            mSource = type;
            return this;
        }

        /** Builds the {@link WebPage}. */
        public @NonNull WebPage build() {
            return new WebPage(this);
        }
    }
}
