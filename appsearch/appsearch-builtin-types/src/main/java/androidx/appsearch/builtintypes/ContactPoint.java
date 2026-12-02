/*
 * Copyright 2022 The Android Open Source Project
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

import androidx.annotation.OptIn;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.AppSearchSchema.StringPropertyConfig;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A group of contact information corresponding to a label such as "Home" or "Work".
 */
@Document(name = "builtin:ContactPoint")
public class ContactPoint extends Thing {
    @Document.StringProperty(indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES)
    private final String mLabel;

    @Document.StringProperty(indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES, name =
            "address")
    private final List<String> mAddresses;

    @Document.StringProperty(indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES, name =
            "email")
    private final List<String> mEmails;

    @Document.StringProperty(indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES, name =
            "telephone")
    private final List<String> mTelephones;

    /**
     * Constructor for {@link ContactPoint}.
     *
     * @param builder The builder to construct the {@link ContactPoint} from.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    ContactPoint(@NonNull Builder builder) {
        super(builder.mThingBuilder);
        mLabel = builder.mLabel;
        mAddresses = Collections.unmodifiableList(new ArrayList<>(builder.mAddresses));
        mEmails = Collections.unmodifiableList(new ArrayList<>(builder.mEmails));
        mTelephones = Collections.unmodifiableList(new ArrayList<>(builder.mTelephones));
    }

    /**
     * Copy constructor for {@link ContactPoint}.
     *
     * @param contactPoint The existing {@link ContactPoint} to copy values from.
     */
    @ExperimentalAppSearchApi
    public ContactPoint(@NonNull ContactPoint contactPoint) {
        super(Preconditions.checkNotNull(contactPoint));
        mLabel = contactPoint.mLabel;
        mAddresses = contactPoint.mAddresses;
        mEmails = contactPoint.mEmails;
        mTelephones = contactPoint.mTelephones;
    }

    /**
     * Returns the label of this {@link ContactPoint}.
     *
     * <p>Possible values are "Home", "Work", "Other", or any user defined custom label.
     */
    public @NonNull String getLabel() {
        return mLabel;
    }

    /**
     * Returns a list of flattened postal addresses associated with this contact point. For
     * example, "123 Main St, Any town, USA".
     */
    public @NonNull List<String> getAddresses() {
        return mAddresses;
    }

    /** Returns a list of the email addresses of this {@link ContactPoint}. */
    public @NonNull List<String> getEmails() {
        return mEmails;
    }

    /** Returns a list of the telephone numbers of this {@link ContactPoint}. */
    public @NonNull List<String> getTelephones() {
        return mTelephones;
    }

    /** Builder for {@link ContactPoint}. */
    @Document.BuilderProducer
    public static final class Builder {
        private final Thing.Builder mThingBuilder;
        private String mLabel;
        // Initialization to guarantee those won't be null
        private List<String> mAddresses = Collections.emptyList();
        private List<String> mEmails = Collections.emptyList();
        private List<String> mTelephones = Collections.emptyList();

        /**
         * Constructor for {@link ContactPoint.Builder}.
         *
         * @param namespace Namespace for the {@link ContactPoint} Document. See
         *                  {@link Document.Namespace}.
         * @param id        Unique identifier for the {@link ContactPoint} Document. See
         *                  {@link Document.Id}.
         * @param label     Label of this {@link ContactPoint} document. It could be "Home",
         *                  "Work" or anything user defined.
         */
        public Builder(@NonNull String namespace, @NonNull String id,
                @NonNull String label) {
            mThingBuilder = new Thing.Builder(namespace, id);
            mLabel = Preconditions.checkNotNull(label);
        }

        /**
         * Constructor for {@link Builder} with all the existing values of a
         * {@link ContactPoint}.
         *
         * @param contactPoint The existing {@link ContactPoint} to copy values from.
         */
        public Builder(@NonNull ContactPoint contactPoint) {
            mThingBuilder = new Thing.Builder(contactPoint);
            mLabel = contactPoint.getLabel();
            mAddresses = contactPoint.getAddresses();
            mEmails = contactPoint.getEmails();
            mTelephones = contactPoint.getTelephones();
        }

        /**
         * Sets the user-provided opaque document score of the current AppSearch document, which can
         * be used for ranking using
         * {@link androidx.appsearch.app.SearchSpec.RankingStrategy#RANKING_STRATEGY_DOCUMENT_SCORE}.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.Score} for more information on
         * score.
         */
        public @NonNull Builder setDocumentScore(int documentScore) {
            mThingBuilder.setDocumentScore(documentScore);
            return this;
        }

        /**
         * Sets the creation timestamp for the current AppSearch entity, in milliseconds using the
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
        public @NonNull Builder setCreationTimestampMillis(long creationTimestampMillis) {
            mThingBuilder.setCreationTimestampMillis(creationTimestampMillis);
            return this;
        }

        /**
         * Sets the time-to-live (TTL) for the current AppSearch document as a duration in
         * milliseconds.
         *
         * <p>The document will be automatically deleted when the TTL expires.
         *
         * <p>If not set, then the document will never expire.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.TtlMillis} for more information on
         * TTL.
         */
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

        /** Clears the aliases, if any, for the item. */
        public @NonNull Builder clearAlternateNames() {
            mThingBuilder.clearAlternateNames();
            return this;
        }

        /** Sets the description for the item. */
        public @NonNull Builder setDescription(@Nullable String description) {
            mThingBuilder.setDescription(description);
            return this;
        }

        /** Sets the URL for an image of the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setImage(@Nullable String image) {
            mThingBuilder.setImage(image);
            return this;
        }

        /**
         * Sets the deeplink URL of the item.
         *
         * <p>If this item can be displayed by any system UI surface, or can be read by another
         * Android package, through one of the
         * {@link androidx.appsearch.app.SetSchemaRequest.Builder} methods, this {@code url}
         * should act as a deeplink into the activity that can open it. Callers should be able to
         * construct an {@link android.content.Intent#ACTION_VIEW} intent with the {@code url} as
         * the {@link android.content.Intent#setData(android.net.Uri)} to view the item inside your
         * application.
         *
         * <p>See <a href="//training/basics/intents/filters">Allowing Other Apps to Start Your
         * Activity</a> for more details on how to make activities in your app open for use by other
         * apps by defining intent filters.
         */
        public @NonNull Builder setUrl(@Nullable String url) {
            mThingBuilder.setUrl(url);
            return this;
        }

        /**
         * Add a new action to the list of potential actions for this document.
         */
        @ExperimentalAppSearchApi
        public @NonNull Builder addPotentialAction(@NonNull PotentialAction newPotentialAction) {
            mThingBuilder.addPotentialAction(newPotentialAction);
            return this;
        }

        /** Sets a list of potential actions for this document. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setPotentialActions(
                @Nullable List<PotentialAction> newPotentialActions) {
            mThingBuilder.setPotentialActions(newPotentialActions);
            return this;
        }

        /**
         * Clear all the potential actions for this document.
         */
        @ExperimentalAppSearchApi
        public @NonNull Builder clearPotentialActions() {
            mThingBuilder.clearPotentialActions();
            return this;
        }

        /** Sets the flattened postal addresses. */
        public @NonNull Builder setAddresses(@NonNull List<String> addresses) {
            mAddresses = Preconditions.checkNotNull(addresses);
            return this;
        }

        /** Sets the email addresses. */
        public @NonNull Builder setEmails(@NonNull List<String> emails) {
            mEmails = Preconditions.checkNotNull(emails);
            return this;
        }

        /** Sets the telephone numbers. */
        public @NonNull Builder setTelephones(@NonNull List<String> telephones) {
            mTelephones = Preconditions.checkNotNull(telephones);
            return this;
        }

        /** Builds the {@link ContactPoint}. */
        public @NonNull ContactPoint build() {
            return new ContactPoint(this);
        }
    }
}
