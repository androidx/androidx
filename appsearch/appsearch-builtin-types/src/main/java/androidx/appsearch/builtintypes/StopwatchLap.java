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
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * An AppSearch document representing a {@link StopwatchLap} entity.
 *
 * <p>A {@link Stopwatch} can create a Lap, which will take a snapshot of the duration from when the
 * previous Lap was created to when the new Lap is created. For example: if a {@link Stopwatch}
 * starts at 12:00, creates a Lap at 12:05, and creates another Lap at 12:15, then it would have
 * created two Laps with 5 minutes duration and 10 minutes duration respectively.
 */
@Document(name = "builtin:StopwatchLap")
public class StopwatchLap extends Thing {
    @Document.LongProperty
    private final int mLapNumber;

    @Document.LongProperty
    private final long mLapDurationMillis;

    @Document.LongProperty
    private final long mAccumulatedLapDurationMillis;

    /**
     * Constructor for {@link StopwatchLap}.
     *
     * @param builder The builder to construct the {@link StopwatchLap} from.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    StopwatchLap(@NonNull Builder builder) {
        super(builder.mThingBuilder);
        mLapNumber = builder.mLapNumber;
        mLapDurationMillis = builder.mLapDurationMillis;
        mAccumulatedLapDurationMillis = builder.mAccumulatedLapDurationMillis;
    }

    /**
     * Copy constructor for {@link StopwatchLap}.
     *
     * @param stopwatchLap The existing {@link StopwatchLap} to copy values from.
     */
    @ExperimentalAppSearchApi
    public StopwatchLap(@NonNull StopwatchLap stopwatchLap) {
        super(Preconditions.checkNotNull(stopwatchLap));
        mLapNumber = stopwatchLap.mLapNumber;
        mLapDurationMillis = stopwatchLap.mLapDurationMillis;
        mAccumulatedLapDurationMillis = stopwatchLap.mAccumulatedLapDurationMillis;
    }

    /** Returns the position of the current {@link StopwatchLap}, starting at 1. */
    public int getLapNumber() {
        return mLapNumber;
    }

    /**
     * Returns the total duration in milliseconds accumulated by the current {@link StopwatchLap}.
     */
    public long getLapDurationMillis() {
        return mLapDurationMillis;
    }

    /**
     * Returns the total duration in milliseconds accumulated by all the {@link StopwatchLap}
     * instances up to and including this one.
     */
    public long getAccumulatedLapDurationMillis() {
        return mAccumulatedLapDurationMillis;
    }

    /** Builder for {@link StopwatchLap}. */
    @Document.BuilderProducer
    public static final class Builder {
        private final Thing.Builder mThingBuilder;
        private int mLapNumber;
        private long mLapDurationMillis;
        private long mAccumulatedLapDurationMillis;

        /**
         * Constructor for {@link StopwatchLap.Builder}.
         *
         * @param namespace Namespace for the Document. See {@link Document.Namespace}.
         * @param id Unique identifier for the Document. See {@link Document.Id}.
         */
        public Builder(@NonNull String namespace, @NonNull String id) {
            mThingBuilder = new Thing.Builder(namespace, id);
        }

        /**
         * Constructor for {@link StopwatchLap.Builder} with all the existing values.
         *
         * @param stopwatchLap The existing {@link StopwatchLap} to copy values from.
         */
        public Builder(@NonNull StopwatchLap stopwatchLap) {
            mThingBuilder = new Thing.Builder(stopwatchLap);

            this.mLapNumber = stopwatchLap.getLapNumber();
            this.mLapDurationMillis = stopwatchLap.getLapDurationMillis();
            this.mAccumulatedLapDurationMillis =
                    stopwatchLap.getAccumulatedLapDurationMillis();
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

        /** Sets the position of the current {@link StopwatchLap}, starting at 1. */
        public @NonNull Builder setLapNumber(int lapNumber) {
            Preconditions.checkArgument(lapNumber >= 1, "Lap number must start at 1");
            mLapNumber = lapNumber;
            return this;
        }

        /**
         * Sets the total duration in milliseconds accumulated by the current {@link StopwatchLap}.
         */
        public @NonNull Builder setLapDurationMillis(long lapDurationMillis) {
            mLapDurationMillis = lapDurationMillis;
            return this;
        }

        /**
         * Sets the total duration in milliseconds accumulated by all the {@link StopwatchLap}
         * instances up to and including this one.
         */
        public @NonNull Builder setAccumulatedLapDurationMillis(long accumulatedLapDurationMillis) {
            mAccumulatedLapDurationMillis = accumulatedLapDurationMillis;
            return this;
        }

        /** Builds the {@link StopwatchLap}. */
        public @NonNull StopwatchLap build() {
            return new StopwatchLap(this);
        }
    }
}
