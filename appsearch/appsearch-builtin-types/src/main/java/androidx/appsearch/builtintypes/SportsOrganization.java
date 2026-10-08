/*
 * Copyright 2025 The Android Open Source Project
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

import android.graphics.Color;

import androidx.annotation.OptIn;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.serializers.ColorAsLongSerializer;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * AppSearch document representing a {@link SportsOrganization} entity.
 */
@Document(name = "builtin:SportsOrganization")
public class SportsOrganization extends Organization {

    @Document.StringProperty
    private @NonNull String mSport;

    @Document.LongProperty(serializer = ColorAsLongSerializer.class)
    private @Nullable Color mAccentColor;

    /**
     * Constructor for {@link SportsOrganization}.
     *
     * @param builder The builder to construct the {@link SportsOrganization} from.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    SportsOrganization(@NonNull Builder builder) {
        super(builder.mOrganizationBuilder);
        this.mSport = builder.mSport;
        this.mAccentColor = builder.mAccentColor;
    }

    /**
     * Copy constructor for {@link SportsOrganization}.
     *
     * @param sportsOrganization The existing {@link SportsOrganization} to copy values from.
     */
    @ExperimentalAppSearchApi
    public SportsOrganization(@NonNull SportsOrganization sportsOrganization) {
        super(Preconditions.checkNotNull(sportsOrganization));
        this.mSport = sportsOrganization.mSport;
        this.mAccentColor = sportsOrganization.mAccentColor;
    }

    /**
     * Returns the sport of the sports organization, if set.
     */
    public @NonNull String getSport() {
        return mSport;
    }

    /**
     * Returns the accent colors of the sports organization as
     * a {@link Color}, if set.
     */
    public @Nullable Color getAccentColor() {
        return mAccentColor;
    }

    /**
     * Builder for {@link SportsOrganization}.
     */
    @Document.BuilderProducer
    public static final class Builder {
        private final Organization.Builder mOrganizationBuilder;
        private final @NonNull String mSport;
        private @Nullable Color mAccentColor;

        /**
         * Constructor for {@link SportsOrganization.Builder}.
         *
         * @param namespace Namespace for the Document. See
         * {@link Document.Namespace}.
         * @param id The unique identifier for the Document.
         * @param sport The sport of the sports organization.
         */
        public Builder(@NonNull String namespace, @NonNull String id,
                @NonNull String sport) {
            mOrganizationBuilder = new Organization.Builder(namespace, id);
            mSport = Preconditions.checkNotNull(sport);
        }

        /**
         * Constructor for {@link SportsOrganization.Builder} with all the existing values.
         *
         * @param sportsOrganization The existing {@link SportsOrganization} to copy values from.
         */
        public Builder(@NonNull SportsOrganization sportsOrganization) {
            mOrganizationBuilder = new Organization.Builder(sportsOrganization);
            mSport = sportsOrganization.getSport();
            mAccentColor = sportsOrganization.getAccentColor();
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
            mOrganizationBuilder.setDocumentScore(documentScore);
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
            mOrganizationBuilder.setCreationTimestampMillis(creationTimestampMillis);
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
            mOrganizationBuilder.setDocumentTtlMillis(documentTtlMillis);
            return this;
        }

        /** Sets the name of the item. */
        public @NonNull Builder setName(@Nullable String name) {
            mOrganizationBuilder.setName(name);
            return this;
        }

        /** Adds an alias for the item. */
        public @NonNull Builder addAlternateName(@NonNull String alternateName) {
            mOrganizationBuilder.addAlternateName(alternateName);
            return this;
        }

        /** Sets a list of aliases for the item. */
        public @NonNull Builder setAlternateNames(@Nullable List<String> alternateNames) {
            mOrganizationBuilder.setAlternateNames(alternateNames);
            return this;
        }

        /** Clears the aliases, if any, for the item. */
        public @NonNull Builder clearAlternateNames() {
            mOrganizationBuilder.clearAlternateNames();
            return this;
        }

        /** Sets the description for the item. */
        public @NonNull Builder setDescription(@Nullable String description) {
            mOrganizationBuilder.setDescription(description);
            return this;
        }

        /** Sets the URL for an image of the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setImage(@Nullable String image) {
            mOrganizationBuilder.setImage(image);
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
            mOrganizationBuilder.setUrl(url);
            return this;
        }

        /**
         * Add a new action to the list of potential actions for this document.
         */
        @ExperimentalAppSearchApi
        public @NonNull Builder addPotentialAction(@NonNull PotentialAction newPotentialAction) {
            mOrganizationBuilder.addPotentialAction(newPotentialAction);
            return this;
        }

        /** Sets a list of potential actions for this document. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setPotentialActions(
                @Nullable List<PotentialAction> newPotentialActions) {
            mOrganizationBuilder.setPotentialActions(newPotentialActions);
            return this;
        }

        /**
         * Clear all the potential actions for this document.
         */
        @ExperimentalAppSearchApi
        public @NonNull Builder clearPotentialActions() {
            mOrganizationBuilder.clearPotentialActions();
            return this;
        }

        /**
         * Sets the logo of the organization.
         */
        public @NonNull Builder setLogo(@Nullable ImageObject logo) {
            mOrganizationBuilder.setLogo(logo);
            return this;
        }

        /**
         * Sets the accent color of the sports organization as
         * a {@link Color}.
         *
         * @param accentColor The accent color of the sports organization.
         */
        public @NonNull Builder setAccentColor(@Nullable Color accentColor) {
            this.mAccentColor = accentColor;
            return this;
        }

        /** Builds the {@link SportsOrganization}. */
        public @NonNull SportsOrganization build() {
            return new SportsOrganization(this);
        }
    }
}