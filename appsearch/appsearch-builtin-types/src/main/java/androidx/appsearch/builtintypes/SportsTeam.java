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
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * AppSearch document representing a {@link SportsTeam} entity.
 */
@Document(name = "builtin:SportsTeam")
public class SportsTeam extends SportsOrganization {

    @Document.LongProperty
    private long mWins;

    @Document.LongProperty
    private long mLosses;

    @Document.LongProperty
    private long mTies;

    @Document.LongProperty
    private long mOvertimeLosses;

    @Document.LongProperty
    private long mOvertimeWins;

    @Document.StringProperty
    private @Nullable String mFormattedRecord;

    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    SportsTeam(@NonNull Builder builder) {
        super(builder.mSportsOrganizationBuilder);
        this.mWins = builder.mWins;
        this.mLosses = builder.mLosses;
        this.mTies = builder.mTies;
        this.mOvertimeLosses = builder.mOvertimeLosses;
        this.mOvertimeWins = builder.mOvertimeWins;
        this.mFormattedRecord = builder.mFormattedRecord;
    }

    /**
     * Copy constructor for {@link SportsTeam}.
     *
     * @param sportsTeam The existing {@link SportsTeam} to copy values from.
     */
    @ExperimentalAppSearchApi
    public SportsTeam(@NonNull SportsTeam sportsTeam) {
        super(Preconditions.checkNotNull(sportsTeam));
        this.mWins = sportsTeam.mWins;
        this.mLosses = sportsTeam.mLosses;
        this.mTies = sportsTeam.mTies;
        this.mOvertimeLosses = sportsTeam.mOvertimeLosses;
        this.mOvertimeWins = sportsTeam.mOvertimeWins;
        this.mFormattedRecord = sportsTeam.mFormattedRecord;
    }

    /**
     * Returns the number of wins of the sports team.
     */
    public long getWins() {
        return mWins;
    }

    /**
     * Returns the number of losses of the sports team.
     */
    public long getLosses() {
        return mLosses;
    }

    /**
     * Returns the number of ties of the sports team.
     */
    public long getTies() {
        return mTies;
    }

    /**
     * Returns the number of overtime losses of the sports team.
     */
    public long getOvertimeLosses() {
        return mOvertimeLosses;
    }

    /**
     * Returns the number of overtime wins of the sports team.
     */
    public long getOvertimeWins() {
        return mOvertimeWins;
    }

    /**
     * Returns the formatted record of the sports team.
     *
     * eg: "10 - 5", "10 - 5 (3 - 2)", "10 - 5 (3 - 2) - 1 OT" depending
     * on the sport.
     */
    public @Nullable String getFormattedRecord() {
        return mFormattedRecord;
    }

    /**
     * Builder for {@link SportsTeam}.
     */
    @Document.BuilderProducer
    public static final class Builder {
        private final SportsOrganization.Builder mSportsOrganizationBuilder;
        // Initialize the default values to 0.
        private long mWins = 0;
        private long mLosses = 0;
        private long mTies = 0;
        private long mOvertimeLosses = 0;
        private long mOvertimeWins = 0;
        private @Nullable String mFormattedRecord;

        /**
         * Constructor for {@link SportsTeam.Builder}.
         *
         * @param namespace Namespace for the Document. See
         * {@link Document.Namespace}.
         * @param id The unique identifier for the Document.
         * @param sport The sport of the sports team.
         */
        public Builder(@NonNull String namespace, @NonNull String id,
                @NonNull String sport) {
            mSportsOrganizationBuilder = new SportsOrganization.Builder(namespace, id, sport);
        }

        /**
         * Constructor for {@link SportsTeam.Builder} with all the existing values.
         *
         * @param sportsTeam The existing {@link SportsTeam} to copy values from.
         */
        public Builder(@NonNull SportsTeam sportsTeam) {
            mSportsOrganizationBuilder = new SportsOrganization.Builder(sportsTeam);
            this.mWins = sportsTeam.getWins();
            this.mLosses = sportsTeam.getLosses();
            this.mTies = sportsTeam.getTies();
            this.mOvertimeLosses = sportsTeam.getOvertimeLosses();
            this.mOvertimeWins = sportsTeam.getOvertimeWins();
            this.mFormattedRecord = sportsTeam.getFormattedRecord();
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
            mSportsOrganizationBuilder.setDocumentScore(documentScore);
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
            mSportsOrganizationBuilder.setCreationTimestampMillis(creationTimestampMillis);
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
            mSportsOrganizationBuilder.setDocumentTtlMillis(documentTtlMillis);
            return this;
        }

        /** Sets the name of the item. */
        public @NonNull Builder setName(@Nullable String name) {
            mSportsOrganizationBuilder.setName(name);
            return this;
        }

        /** Adds an alias for the item. */
        public @NonNull Builder addAlternateName(@NonNull String alternateName) {
            mSportsOrganizationBuilder.addAlternateName(alternateName);
            return this;
        }

        /** Sets a list of aliases for the item. */
        public @NonNull Builder setAlternateNames(@Nullable List<String> alternateNames) {
            mSportsOrganizationBuilder.setAlternateNames(alternateNames);
            return this;
        }

        /** Clears the aliases for the item. */
        public @NonNull Builder clearAlternateNames() {
            mSportsOrganizationBuilder.clearAlternateNames();
            return this;
        }

        /** Sets a description of the item. */
        public @NonNull Builder setDescription(@Nullable String description) {
            mSportsOrganizationBuilder.setDescription(description);
            return this;
        }

        /** Sets an image of the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setImage(@Nullable String image) {
            mSportsOrganizationBuilder.setImage(image);
            return this;
        }

        /** Sets the URL of the item. */
        public @NonNull Builder setUrl(@Nullable String url) {
            mSportsOrganizationBuilder.setUrl(url);
            return this;
        }

        /** Adds a potential action for the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder addPotentialAction(@NonNull PotentialAction potentialAction) {
            mSportsOrganizationBuilder.addPotentialAction(potentialAction);
            return this;
        }

        /** Sets a list of potential actions for the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setPotentialActions(
                @Nullable List<PotentialAction> potentialActions) {
            mSportsOrganizationBuilder.setPotentialActions(potentialActions);
            return this;
        }

        /** Clears the potential actions for the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder clearPotentialActions() {
            mSportsOrganizationBuilder.clearPotentialActions();
            return this;
        }

        /**
         * Sets the logo of the organization.
         *
         * @param logo The {@link ImageObject} representing the logo of the organization.
         */
        public @NonNull Builder setLogo(@Nullable ImageObject logo) {
            mSportsOrganizationBuilder.setLogo(logo);
            return this;
        }

        /**
         * Sets the accent color of the sports organization.
         *
         * @param accentColor The accent color of the sports organization.
         */
        public @NonNull Builder setAccentColor(@Nullable Color accentColor) {
            mSportsOrganizationBuilder.setAccentColor(accentColor);
            return this;
        }

        /**
         * Sets the number of wins of the sports team.
         *
         * @param wins The number of wins of the sports team.
         */
        public @NonNull Builder setWins(long wins) {
            this.mWins = wins;
            return this;
        }

        /**
         * Sets the number of losses of the sports team.
         *
         * @param losses The number of losses of the sports team.
         */
        public @NonNull Builder setLosses(long losses) {
            this.mLosses = losses;
            return this;
        }

        /**
         * Sets the number of ties of the sports team.
         *
         * @param ties The number of ties of the sports team.
         */
        public @NonNull Builder setTies(long ties) {
            this.mTies = ties;
            return this;
        }

        /**
         * Sets the number of overtime losses of the sports team.
         *
         * @param overtimeLosses The number of overtime losses of the
         * sports team.
         */
        public @NonNull Builder setOvertimeLosses(long overtimeLosses) {
            this.mOvertimeLosses = overtimeLosses;
            return this;
        }

        /**
         * Sets the number of overtime wins of the sports team.
         *
         * @param overtimeWins The number of overtime wins of the sports team.
         */
        public @NonNull Builder setOvertimeWins(long overtimeWins) {
            this.mOvertimeWins = overtimeWins;
            return this;
        }

        /**
         * Sets the formatted record of the sports team.
         *
         * eg: "10 - 5", "10 - 5 (3 - 2)", "10 - 5 (3 - 2) - 1 OT" depending
         * on the sport.
         *
         * @param formattedRecord The formatted record of the sports team.
         */
        public @NonNull Builder setFormattedRecord(@Nullable String formattedRecord) {
            this.mFormattedRecord = formattedRecord;
            return this;
        }

        /** Builds the {@link SportsTeam}. */
        public @NonNull SportsTeam build() {
            return new SportsTeam(this);
        }
    }
}